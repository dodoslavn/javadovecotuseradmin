package eu.fordo.mailadmin.model;

import java.time.Instant;

public class DovecotAccount {
    private long id;
    private String username;
    private String passwordHash;
    private String status; // "active" | "disabled"
    private String mailboxName; // mailbox name (not a path); stored in column mail_folder; several addresses may share one
    private Instant createdAt;
    private Instant updatedAt;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getMailboxName() { return mailboxName; }
    public void setMailboxName(String mailboxName) { this.mailboxName = mailboxName; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
