package eu.fordo.mailadmin.service;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.ShutdownSignalException;

import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;

/**
 * Checks RabbitMQ settings without saving them: connects, logs in to the vhost and verifies that the
 * exchange and the status queue already exist. Never creates anything on the broker. Throws with the
 * broker's/driver's reason on failure.
 */
public final class RabbitMqConnectionTest {

    private static final int TIMEOUT_MS = 5000;

    private RabbitMqConnectionTest() {}

    public static void run(String host, int port, String vhost, String username, String password, String exchange,
            String queue)
            throws Exception {
        ConnectionFactory factory = new ConnectionFactory();
        factory.setHost(host);
        factory.setPort(port);
        factory.setVirtualHost(vhost);
        factory.setUsername(username);
        factory.setPassword(password);
        factory.setConnectionTimeout(TIMEOUT_MS);
        factory.setHandshakeTimeout(TIMEOUT_MS);
        factory.setChannelRpcTimeout(TIMEOUT_MS);
        factory.setAutomaticRecoveryEnabled(false);

        try (Connection connection = factory.newConnection("tomcatdovecotuseradmin-config-test");
             Channel channel = connection.createChannel()) {
            channel.exchangeDeclarePassive(exchange);
            channel.queueDeclarePassive(queue.isBlank() ? SyncStatusRabbitMqConsumer.DEFAULT_QUEUE : queue);
        }
    }

    /** A short human reason for a failed run: the broker's reply text if it closed on us, else the first message in the cause chain. */
    public static String reason(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof ShutdownSignalException sse) {
                if (sse.getReason() instanceof AMQP.Connection.Close close) {
                    return close.getReplyText();
                }
                if (sse.getReason() instanceof AMQP.Channel.Close close) {
                    return close.getReplyText();
                }
            }
            if (c instanceof TimeoutException || c instanceof SocketTimeoutException) {
                return "timed out, no response within " + TIMEOUT_MS / 1000 + " s";
            }
            if (c.getMessage() != null && !c.getMessage().isBlank()) {
                return c.getMessage();
            }
        }
        return t.getClass().getSimpleName();
    }
}
