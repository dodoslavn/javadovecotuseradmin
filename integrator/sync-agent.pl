#!/usr/bin/perl
# javaDovecotAdmin sync agent — runs on the mail server, keeps Dovecot's passdb file in sync
# with the dovecot_accounts table.
#
# Flow: consume "account.changed" signals from RabbitMQ (topic exchange, same broker/exchange
# the website publishes to) -> debounce bursts of changes into one run -> read the current
# active account list directly from the app database (MariaDB, MySQL, or PostgreSQL — same
# db.system choice as the website; a narrowly-scoped read-only DB user, separate from the
# website's own credentials — this user can only SELECT from dovecot_accounts, so a compromised
# agent can't read web_accounts or write anything) -> write passdb atomically
# (temp file + rename, never edited in place) -> reload Dovecot -> publish an ok/error status
# back on "sync.status" (same plain-text ok/error + detail convention the website already
# consumes — see SyncStatusRabbitMqConsumer.java).
#
# Config lives in /etc/mailadmin/sync-agent.conf, next to the website's own
# config.properties — same simple key=value format, deliberately not a Perl module so the
# agent has nothing to vet beyond apt packages.
use strict;
use warnings;
use AnyEvent;
use AnyEvent::RabbitMQ;
use DBI;
use File::Temp qw(tempfile);
use POSIX qw(strftime);

my $CONFIG_PATH = $ENV{MAILADMIN_SYNC_AGENT_CONF} || '/etc/mailadmin/sync-agent.conf';
my $RECONNECT_DELAY = 10; # seconds — matches the website's own RabbitMQ consumer backoff

sub log_msg {
    my ($level, $msg) = @_;
    printf STDERR "%s [%s] %s\n", strftime('%Y-%m-%d %H:%M:%S', localtime), $level, $msg;
}

sub load_config {
    my %cfg;
    open my $fh, '<', $CONFIG_PATH or die "Cannot read $CONFIG_PATH: $!\n";
    while (my $line = <$fh>) {
        chomp $line;
        $line =~ s/^\s+|\s+$//g;
        next if $line eq '' || $line =~ /^#/;
        my ($key, $value) = split /=/, $line, 2;
        next unless defined $value;
        $cfg{$key} = $value;
    }
    close $fh;
    return \%cfg;
}

my $cfg = load_config();

# Build the DBI DSN for the configured db.system. MariaDB and MySQL share the DBD::MariaDB
# driver (it speaks both wire protocols); PostgreSQL uses DBD::Pg. The default (no db.system)
# is mariadb, matching installs that predate multi-DB support. Mirrors DbSystem.java on the
# website side — keep the accepted values in sync.
sub build_dsn {
    my $system = lc($cfg->{'db.system'} || 'mariadb');
    my $name = $cfg->{'db.name'};
    my $host = $cfg->{'db.host'};
    if ($system eq 'postgresql') {
        return sprintf('DBI:Pg:dbname=%s;host=%s;port=%s', $name, $host, $cfg->{'db.port'} || 5432);
    }
    # mariadb / mysql
    return sprintf('DBI:MariaDB:database=%s;host=%s;port=%s', $name, $host, $cfg->{'db.port'} || 3306);
}

# Write @$lines to $path atomically: temp file in the same dir -> fsync-on-close -> rename.
# Returns (1, undef) on success or (0, "reason"). Never edits the target in place, so a crash
# mid-write can't leave Dovecot reading a half-written file.
sub write_atomic {
    my ($path, $lines) = @_;
    my ($fh, $tmp_path) = eval { tempfile("$path.XXXXXX", UNLINK => 0) };
    return (0, "tempfile failed: $@") unless $fh;
    print $fh $_ for @$lines;
    close $fh;
    chmod 0640, $tmp_path;
    unless (rename($tmp_path, $path)) {
        my $err = $!;
        unlink $tmp_path;
        return (0, "rename into place failed: $err");
    }
    return (1, undef);
}

# --- The actual sync: pull accounts, write passdb (+ userdb), reload Dovecot. Returns (ok, detail). ---
sub run_sync {
    my $dsn = build_dsn();
    my $dbh = eval {
        DBI->connect($dsn, $cfg->{'db.user'}, $cfg->{'db.password'}, { RaiseError => 1, AutoCommit => 1, PrintError => 0 });
    };
    if (!$dbh) {
        return (0, "db connect failed: " . ($@ || $DBI::errstr || 'unknown error'));
    }

    my $rows = eval {
        $dbh->selectall_arrayref(
            "SELECT username, password_hash, mail_folder FROM dovecot_accounts WHERE status = 'active' ORDER BY username",
        );
    };
    if (!$rows) {
        my $err = $@ || $DBI::errstr || 'unknown error';
        $dbh->disconnect;
        return (0, "query failed: $err");
    }
    $dbh->disconnect;

    # passdb: username:password_hash, one active account per line.
    my $passdb_path = $cfg->{'dovecot.passdb_path'} or return (0, "dovecot.passdb_path not set in $CONFIG_PATH");
    my @passdb_lines = map { "$_->[0]:$_->[1]\n" } @$rows;
    my ($ok, $err) = write_atomic($passdb_path, \@passdb_lines);
    return (0, "passdb: $err") unless $ok;

    # Mailbox map (optional): one "email<TAB>path" line per active account that has a mailbox
    # name. This is the Postfix virtual_mailbox_maps source (hash:). The DB stores only the bare
    # name chosen in the web UI; the on-disk layout lives HERE, on the mail host, as a template
    # (mailbox.path_template) with placeholders substituted per account:
    #   $USER   the mailbox name from the DB        $LOCAL  the address local part (before @)
    #   $DOMAIN the address domain (after @)        $EMAIL  the full address
    # e.g. template "$DOMAIN/$USER/Maildir/" + dodoslav@fordo.eu -> "fordo.eu/dodoslav/Maildir/".
    # Several addresses may share one name (shared mailbox). Defence in depth: every substituted
    # value is rejected if it contains a slash, backslash, "..", or whitespace, so neither a
    # crafted name nor a crafted address can escape the mailbox base — only the template author's
    # own slashes shape the path. Skipped entirely if map_path or path_template isn't configured.
    my $map_path = $cfg->{'mailbox.map_path'};
    my $template = $cfg->{'mailbox.path_template'};
    if (defined $map_path && $map_path ne '' && defined $template && $template ne '') {
        my @map_lines;
        for my $row (@$rows) {
            my ($email, undef, $name) = @$row;
            next unless defined $name && $name ne '';
            my ($local, $domain) = split /\@/, $email, 2;
            $local  //= $email;
            $domain //= '';
            my $unsafe = 0;
            for my $v ($name, $local, $domain, $email) {
                $unsafe = 1 if $v =~ m{[/\\\s]} || $v =~ /\.\./;
            }
            if ($unsafe) {
                log_msg('ERROR', "skipping mailbox map entry for $email: unsafe name/address component");
                next;
            }
            my $path = $template;
            $path =~ s/\$USER/$name/g;
            $path =~ s/\$DOMAIN/$domain/g;
            $path =~ s/\$LOCAL/$local/g;
            $path =~ s/\$EMAIL/$email/g;
            push @map_lines, "$email\t$path\n";
        }
        ($ok, $err) = write_atomic($map_path, \@map_lines);
        return (0, "mailbox map: $err") unless $ok;

        # Rebuild the hash db (e.g. "postmap /etc/postfix/virtual-mailbox"). Separate from the
        # Dovecot reload below — this is Postfix's map, that's Dovecot's passdb.
        my $map_reload = $cfg->{'mailbox.reload_command'};
        if (defined $map_reload && $map_reload ne '') {
            my $out = `$map_reload 2>&1`;
            if ($? != 0) {
                chomp $out;
                return (0, "mailbox map written but reload failed: $out");
            }
        }
    }

    my $reload_cmd = $cfg->{'dovecot.reload_command'} || 'doveadm reload';
    my $reload_output = `$reload_cmd 2>&1`;
    if ($? != 0) {
        chomp $reload_output;
        return (0, "synced " . scalar(@$rows) . " accounts but reload failed: $reload_output");
    }

    return (1, "Synced " . scalar(@$rows) . " accounts");
}

# --- RabbitMQ: consume account.changed (debounced), publish sync.status, reconnect-with-backoff ---
my $rmq;              # the connection object, set once connected (on_success)
my $chan;             # the open channel — publish()/consume() live here, not on $rmq
my $connecting;        # strong reference to the in-flight/connected client object; without
                        # this, nothing keeps it alive between dispatching connect() and its
                        # on_success callback firing, so Perl garbage-collects it mid-handshake
my $debounce_timer;
my $reconnect_timer;

sub publish_status {
    my ($ok, $detail) = @_;
    unless ($chan) {
        log_msg('ERROR', "Can't publish sync.status, not connected: $detail");
        return;
    }
    my $body = ($ok ? "ok" : "error") . ($detail ? "\n$detail" : '');
    # publish() lives on the channel object, not the top-level connection ($rmq) — the
    # connection just negotiates the link; all actual AMQP operations go through a channel.
    $chan->publish(
        exchange    => $cfg->{'rabbitmq.exchange'},
        routing_key => 'sync.status',
        body        => $body,
    );
}

sub schedule_sync {
    undef $debounce_timer;
    my $delay = $cfg->{'sync.debounce_seconds'} || 5;
    $debounce_timer = AnyEvent->timer(
        after => $delay,
        cb    => sub {
            undef $debounce_timer;
            log_msg('INFO', 'Debounce window elapsed, running sync');
            my ($ok, $detail) = run_sync();
            log_msg($ok ? 'INFO' : 'ERROR', $detail);
            publish_status($ok, $detail);
        },
    );
}

sub reconnect_later {
    undef $rmq;
    undef $chan;
    undef $connecting;
    undef $reconnect_timer;
    $reconnect_timer = AnyEvent->timer(
        after => $RECONNECT_DELAY,
        cb    => sub { undef $reconnect_timer; connect_and_consume(); },
    );
}

sub connect_and_consume {
    $connecting = AnyEvent::RabbitMQ->new->load_xml_spec;
    $connecting->connect(
        host       => $cfg->{'rabbitmq.host'},
        port       => $cfg->{'rabbitmq.port'} || 5672,
        vhost      => $cfg->{'rabbitmq.vhost'} || '/',
        user       => $cfg->{'rabbitmq.username'},
        pass       => $cfg->{'rabbitmq.password'},
        timeout    => 10,
        on_success => sub {
            my $ar = shift;
            $rmq = $ar;
            $ar->open_channel(
                on_success => sub {
                    my $channel = shift;
                    $chan = $channel;
                    $channel->declare_exchange(
                        exchange   => $cfg->{'rabbitmq.exchange'},
                        type       => 'topic',
                        durable    => 1,
                        on_success => sub {
                            $channel->declare_queue(
                                queue      => 'mailadmin.sync-agent',
                                durable    => 1,
                                on_success => sub {
                                    my $frame = shift;
                                    my $queue = $frame->method_frame->queue;
                                    $channel->bind_queue(
                                        queue       => $queue,
                                        exchange    => $cfg->{'rabbitmq.exchange'},
                                        # Must match the website's rabbitmq.routingKey (what it
                                        # publishes change signals with). Default account.changed.
                                        routing_key => $cfg->{'rabbitmq.routingKey'} || 'account.changed',
                                        on_success  => sub {
                                            log_msg('INFO', 'Connected to RabbitMQ, waiting for account.changed signals');
                                            # no_ack: a lost signal just means the next change (or a manual
                                            # "Force sync now") triggers the catch-up — not worth the
                                            # complexity of manual ack/requeue for a pure nudge.
                                            $channel->consume(
                                                queue      => $queue,
                                                no_ack     => 1,
                                                on_consume => sub {
                                                    log_msg('INFO', 'Received account.changed, (re)starting debounce window');
                                                    schedule_sync();
                                                },
                                            );
                                        },
                                        on_failure => sub { log_msg('ERROR', "bind_queue failed: @_"); reconnect_later(); },
                                    );
                                },
                                on_failure => sub { log_msg('ERROR', "declare_queue failed: @_"); reconnect_later(); },
                            );
                        },
                        on_failure => sub { log_msg('ERROR', "declare_exchange failed: @_"); reconnect_later(); },
                    );
                },
                on_failure => sub { log_msg('ERROR', "open_channel failed: @_"); reconnect_later(); },
            );
        },
        on_failure => sub {
            log_msg('ERROR', "RabbitMQ connect failed: @_");
            reconnect_later();
        },
        on_close => sub {
            log_msg('ERROR', 'RabbitMQ connection closed unexpectedly');
            reconnect_later();
        },
    );
}

log_msg('INFO', "Starting, config=$CONFIG_PATH");
connect_and_consume();
AnyEvent->condvar->recv;
