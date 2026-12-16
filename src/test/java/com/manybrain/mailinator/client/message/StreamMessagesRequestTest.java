package com.manybrain.mailinator.client.message;

import com.manybrain.mailinator.client.JerseyClient;
import com.manybrain.mailinator.client.Request;
import com.sun.net.httpserver.HttpServer;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.client.ClientResponseFilter;
import jakarta.ws.rs.client.WebTarget;
import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.FilterInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class StreamMessagesRequestTest
{
    private HttpServer server;
    private Client client;
    private ExecutorService executor;
    private CountDownLatch finishResponse;
    private WebTarget domainTarget;
    private WebTarget inboxTarget;
    private final AtomicBoolean responseClosed = new AtomicBoolean();
    private volatile String body = "{\"ping\":1}\r\n\r\n"
            + "{\"id\":\"message-1\",\"to\":\"test\",\"subject\":\"Hello 世界\"}\r\n";
    private volatile boolean holdOpen = true;
    private volatile int status = 200;
    private volatile String accept;
    private volatile String authorization;
    private volatile String userAgent;
    private volatile String path;

    @BeforeEach
    void setUp() throws Exception
    {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        finishResponse = new CountDownLatch(1);
        server.createContext("/domains/example.com/stream", exchange -> {
            accept = exchange.getRequestHeaders().getFirst("Accept");
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            userAgent = exchange.getRequestHeaders().getFirst("User-Agent");
            path = exchange.getRequestURI().getPath();
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(status, 0);
            try
            {
                exchange.getResponseBody().write(body.getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
                if (holdOpen) finishResponse.await(5, TimeUnit.SECONDS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
            finally
            {
                exchange.close();
            }
        });
        server.start();
        client = ClientBuilder.newClient(JerseyClient.STREAM_CLIENT.getConfiguration())
                .property(ClientProperties.READ_TIMEOUT, 3000);
        client.register((ClientResponseFilter) (request, response) ->
                response.setEntityStream(new FilterInputStream(response.getEntityStream()) {
                    @Override
                    public void close() throws IOException
                    {
                        responseClosed.set(true);
                        super.close();
                    }
                }));
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        domainTarget = client.target(base + "/domains/{domain}/stream");
        inboxTarget = client.target(base + "/domains/{domain}/stream/{inbox}");
        executor = Executors.newSingleThreadExecutor();
    }

    @AfterEach
    void tearDown() throws Exception
    {
        finishResponse.countDown();
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);
        client.close();
        server.stop(0);
    }

    @Test
    void domainReturnsFirstMessageBeforeServerCloses() throws Exception
    {
        assertFirstMessage(request(false));
        assertEquals("/domains/example.com/stream", path);
    }

    @Test
    void inboxReturnsFirstMessageBeforeServerCloses() throws Exception
    {
        assertFirstMessage(request(true));
        assertEquals("/domains/example.com/stream/test", path);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deliversMultipleMessagesBeforeServerCloses(boolean inbox) throws Exception
    {
        body += "{\"ping\":1}\n{\"id\":\"message-2\"}\n";
        List<String> ids = new ArrayList<>();
        Future<?> result = executor.submit(() -> stream(inbox, message -> {
            ids.add(message.getId());
            return ids.size() < 2;
        }));
        result.get(1, TimeUnit.SECONDS);
        assertEquals(Arrays.asList("message-1", "message-2"), ids);
        assertEquals(1L, finishResponse.getCount());
        assertTrue(responseClosed.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void callbackCanStopAfterFirstMessage(boolean inbox) throws Exception
    {
        body += "{\"id\":\"message-2\"}\n";
        List<String> ids = new ArrayList<>();
        Future<?> result = executor.submit(() -> stream(inbox, message -> {
            ids.add(message.getId());
            return false;
        }));
        result.get(1, TimeUnit.SECONDS);
        assertEquals(Collections.singletonList("message-1"), ids);
        assertTrue(responseClosed.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deliversEveryMessageInInboxFrameAndCompletesAtEof(boolean inbox)
    {
        body = "{\"msgs\":[{\"id\":\"message-1\"},{\"id\":\"message-2\"}]}\n";
        holdOpen = false;
        List<String> ids = new ArrayList<>();
        stream(inbox, message -> { ids.add(message.getId()); return true; });
        assertEquals(Arrays.asList("message-1", "message-2"), ids);
        assertTrue(responseClosed.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void firstMessageReportsPingOnlyEof(boolean inbox)
    {
        body = "\r\n{\"ping\":1}\r\n";
        holdOpen = false;
        NoSuchElementException error = assertThrows(NoSuchElementException.class,
                () -> request(inbox).execute("test-token"));
        assertTrue(error.getMessage().contains("before a message arrived"));
        assertTrue(responseClosed.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void callbackCompletesAtPingOnlyEof(boolean inbox)
    {
        body = "{\"ping\":1}\n";
        holdOpen = false;
        stream(inbox, message -> { fail("ping is not a message"); return true; });
        assertTrue(responseClosed.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void httpErrorsPropagateAndCloseResponse(boolean inbox)
    {
        status = 500;
        body = "server error";
        holdOpen = false;
        WebApplicationException error = assertThrows(WebApplicationException.class,
                () -> request(inbox).execute("test-token"));
        assertEquals(500, error.getResponse().getStatus());
        assertTrue(responseClosed.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void invalidJsonPropagatesAndClosesResponse(boolean inbox)
    {
        body = "not-json\n";
        holdOpen = false;
        assertThrows(RuntimeException.class, () -> request(inbox).execute("test-token"));
        assertTrue(responseClosed.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void callbackFailurePropagatesAndClosesResponse(boolean inbox)
    {
        IllegalStateException failure = new IllegalStateException("consumer failed");
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> stream(inbox, message -> { throw failure; })));
        assertTrue(responseClosed.get());
    }

    private GetStreamDomainMessagesRequest domainRequest()
    {
        return new GetStreamDomainMessagesRequest("example.com") {
            @Override
            WebTarget webTarget() { return domainTarget; }
        };
    }

    private GetStreamInboxMessagesRequest inboxRequest()
    {
        return new GetStreamInboxMessagesRequest("example.com", "test") {
            @Override
            WebTarget webTarget() { return inboxTarget; }
        };
    }

    private Request<Inbox> request(boolean inbox)
    {
        return inbox ? inboxRequest() : domainRequest();
    }

    private void stream(boolean inbox, Predicate<Message> onMessage)
    {
        if (inbox) inboxRequest().stream("test-token", onMessage);
        else domainRequest().stream("test-token", onMessage);
    }

    private void assertFirstMessage(Request<Inbox> request) throws Exception
    {
        Future<Inbox> result = executor.submit(() -> request.execute("test-token"));
        Inbox inbox = result.get(1, TimeUnit.SECONDS);
        assertEquals("example.com", inbox.getDomain());
        assertEquals("Hello 世界", inbox.getMsgs().get(0).getSubject());
        assertEquals("text/event-stream", accept);
        assertEquals("test-token", authorization);
        assertEquals(JerseyClient.USER_AGENT, userAgent);
        assertTrue(responseClosed.get());
        assertEquals("message-1", inbox.getMsgs().get(0).getId());
        assertEquals(1L, finishResponse.getCount(), "server is still holding the response open");
    }
}
