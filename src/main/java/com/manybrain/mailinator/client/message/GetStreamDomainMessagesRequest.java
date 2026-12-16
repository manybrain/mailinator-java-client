package com.manybrain.mailinator.client.message;

import jakarta.ws.rs.client.WebTarget;

import com.manybrain.mailinator.client.JsonUtils;
import com.manybrain.mailinator.client.Request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

import java.util.function.Predicate;

import org.json.simple.JSONObject;

import static com.manybrain.mailinator.client.JerseyClient.BASE_URL;
import static com.manybrain.mailinator.client.JerseyClient.STREAM_CLIENT;
import static com.manybrain.mailinator.client.Utils.emptyIfNull;

import java.util.Collections;

/**
 * Fetches the next message arriving in any inbox of a domain via the Mailinator stream endpoint.
 * <p>
 * The server uses HTTP streaming and sends newline-delimited JSON. Ping frames
 * ({@code {"ping":...}}) are transparently skipped. The first real message is
 * returned as an {@link Inbox}.
 * <p>
 * URL: {@code GET /api/v2/domains/{domain}/stream}
 */
@Builder
@RequiredArgsConstructor
@AllArgsConstructor
public class GetStreamDomainMessagesRequest
        implements Request<Inbox>
{

    private static final String URL = BASE_URL + "/domains/{domain}/stream";

    private static final WebTarget WEB_TARGET = STREAM_CLIENT.target(URL);

    @NonNull
    private final String domain;

    private Boolean full;
    private Integer limit;
    private String throttleInterval;
    private String delete;

    WebTarget webTarget()
    {
        return WEB_TARGET;
    }

    WebTarget requestTarget()
    {
        WebTarget target = webTarget()
                .resolveTemplate("domain", emptyIfNull(domain));
        return StreamMessagesResponse.withOptions(target, full, limit, throttleInterval, delete);
    }

    /**
     * Returns the first message frame and closes the connection immediately.
     *
     * @param apiToken API authentication token
     * @return the next message frame as an inbox
     * @throws java.util.NoSuchElementException if the server closes without a message
     */
    public Inbox execute(String apiToken)
    {
        return StreamMessagesResponse.first(requestTarget(), apiToken, domain);
    }

    /**
     * Delivers messages synchronously on this connection until the server closes it
     * (for example, after the configured limit), or the callback returns false.
     * Blank lines and pings are skipped. Callback exceptions propagate and close
     * the connection. Returning false stops after the current message; the callback
     * is not invoked while waiting for a message, so it is not an idle timeout.
     *
     * @param apiToken API authentication token
     * @param onMessage callback returning true to continue or false to stop
     */
    public void stream(String apiToken, Predicate<Message> onMessage)
    {
        StreamMessagesResponse.stream(requestTarget(), apiToken, domain, onMessage);
    }

    static Inbox parseStreamResponse(String response, String domain)
    {
        if (response == null) return null;
        for (String line : response.split("\\n"))
        {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            JSONObject json = JsonUtils.parseObject(trimmed);
            if (json == null) continue;
            if (json.containsKey("ping")) continue;

            // Already an inbox-shaped payload
            if (json.containsKey("msgs"))
            {
                return Inbox.fromJson(json);
            }

            // Single message payload — wrap it
            Message msg = Message.fromJson(json);
            Inbox inbox = new Inbox();
            inbox.setDomain(domain);
            inbox.setTo(msg.getTo());
            inbox.setMsgs(Collections.singletonList(msg));
            return inbox;
        }
        return null;
    }
}
