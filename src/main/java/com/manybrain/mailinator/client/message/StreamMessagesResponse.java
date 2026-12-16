package com.manybrain.mailinator.client.message;

import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.Predicate;

import static jakarta.ws.rs.core.HttpHeaders.AUTHORIZATION;

final class StreamMessagesResponse
{
    private StreamMessagesResponse() {}

    static WebTarget withOptions(WebTarget target, Boolean full, Integer limit,
                                 String throttleInterval, String delete)
    {
        if (full != null) target = target.queryParam("full", full);
        if (limit != null) target = target.queryParam("limit", limit);
        if (throttleInterval != null) target = target.queryParam("throttleInterval", throttleInterval);
        if (delete != null) target = target.queryParam("delete", delete);
        return target;
    }

    static Inbox first(WebTarget target, String apiToken, String domain)
    {
        Inbox[] first = new Inbox[1];
        read(target, apiToken, domain, inbox -> {
            first[0] = inbox;
            return false;
        });
        if (first[0] == null)
        {
            throw new NoSuchElementException("Message stream ended before a message arrived");
        }
        return first[0];
    }

    static void stream(WebTarget target, String apiToken, String domain, Predicate<Message> onMessage)
    {
        Objects.requireNonNull(onMessage, "onMessage");
        read(target, apiToken, domain, inbox -> {
            for (Message message : inbox.getMsgs())
            {
                if (!onMessage.test(message)) return false;
            }
            return true;
        });
    }

    private static void read(WebTarget target, String apiToken, String domain, Predicate<Inbox> onInbox)
    {
        try (Response response = target.request("text/event-stream")
                .header(AUTHORIZATION, apiToken).get())
        {
            if (response.getStatusInfo().getFamily() != Response.Status.Family.SUCCESSFUL)
            {
                throw new WebApplicationException("Message stream returned HTTP " + response.getStatus(), response);
            }
            if (!response.hasEntity()) return;

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    response.readEntity(InputStream.class), StandardCharsets.UTF_8)))
            {
                String line;
                while ((line = reader.readLine()) != null)
                {
                    Inbox inbox = GetStreamDomainMessagesRequest.parseStreamResponse(line, domain);
                    if (inbox != null && inbox.getMsgs() != null && !inbox.getMsgs().isEmpty()
                            && !onInbox.test(inbox)) return;
                }
            }
        }
        catch (IOException e)
        {
            throw new ProcessingException("Failed to read message stream", e);
        }
    }
}
