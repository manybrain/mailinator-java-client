package com.manybrain.mailinator.client.message;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class StreamMessagesOptionsTest
{
    @Test
    void domainBuilderSendsAllOptionsIncludingFalse()
    {
        URI uri = GetStreamDomainMessagesRequest.builder().domain("example.com")
                .full(false).limit(2).throttleInterval("1s").delete("5m").build()
                .requestTarget().getUri();
        assertEquals("/api/v2/domains/example.com/stream", uri.getPath());
        assertEquals("full=false&limit=2&throttleInterval=1s&delete=5m", uri.getQuery());
    }

    @Test
    void inboxBuilderSendsAllOptions()
    {
        URI uri = GetStreamInboxMessagesRequest.builder().domain("example.com").inbox("test")
                .full(true).limit(1).throttleInterval("5s").delete("1h").build()
                .requestTarget().getUri();
        assertEquals("/api/v2/domains/example.com/stream/test", uri.getPath());
        assertEquals("full=true&limit=1&throttleInterval=5s&delete=1h", uri.getQuery());
    }

    @Test
    void constructorsAndBuildersOmitUnsetOptions()
    {
        assertNull(new GetStreamDomainMessagesRequest("example.com").requestTarget().getUri().getQuery());
        assertNull(new GetStreamInboxMessagesRequest("example.com", "test").requestTarget().getUri().getQuery());
        assertNull(GetStreamDomainMessagesRequest.builder().domain("example.com").build()
                .requestTarget().getUri().getQuery());
        assertNull(GetStreamInboxMessagesRequest.builder().domain("example.com").inbox("test").build()
                .requestTarget().getUri().getQuery());
    }
}
