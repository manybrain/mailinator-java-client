#### How to build this package

##### Prerequisites

* ensure you have `maven3` installed and `Java8`
  * verify it by `mvn -version`  
  
##### Verified, what next ?

* build package by `mvn clean install`
  * built packages are located in `target` directory:
    * `mailinator-client-${version}.jar`
    * `mailinator-client-${version}-sources.jar`
    * `mailinator-client-${version}-javadoc.jar`
  
#### How to use it

Add dependency:

```xml
    <dependencies>
        <dependency>
            <groupId>com.manybrain</groupId>
            <artifactId>mailinator-client</artifactId>
            <version>${version}</version>
        </dependency>
    </dependencies>
```

#### Usage example

##### Create MailinatorClient

```java
MailinatorClient mailinatorClient = new MailinatorClient("yourApiKeyHere");
```

###### Get all messages from domain

```java
Inbox inbox = mailinatorClient.request(new GetInboxRequest("yourDomainNameHere"));
```

###### Get paginated messages from domain and inbox

```java
Inbox inbox = mailinatorClient.request(GetInboxRequest.builder()
                                                       .domain("yourDomainNameHere")
                                                       .limit(1)
                                                       .skip(0)
                                                       .sort(Sort.ASC)
                                                       .build());
```
                                                       
###### Get message
             
```java                                
Message message = mailinatorClient.request(new GetMessageRequest(
                                                                "yourDomainNameHere", 
                                                                "test", 
                                                                "test-1574418771-2639"));
```

#### Streaming messages

The existing constructors fetch the next message and close the connection as soon as
it arrives, even if the server keeps its response open:

```java
Inbox next = mailinatorClient.request(
        new GetStreamInboxMessagesRequest("yourDomainNameHere", "test"));
```

Both stream requests also provide builders with optional `full` (`Boolean`),
`limit` (`Integer`), `throttleInterval` (`String`), and `delete` (`String`) parameters.
Unset options are omitted. The API accepts limits from 1 to 99; `full=true` forces
a limit of 1. Throttling and deletion delays use duration strings such as `"1s"`
and `"5m"`. See the [domain stream API](https://www.mailinator.com/documentation/docs/api/stream-domain-messages/)
and [inbox stream API](https://www.mailinator.com/documentation/docs/api/stream-inbox-messages/).

To receive several messages on one connection, call `stream` with a callback:

```java
GetStreamDomainMessagesRequest request = GetStreamDomainMessagesRequest.builder()
        .domain("yourDomainNameHere")
        .limit(2)
        .throttleInterval("1s")
        .build();

request.stream(System.getenv("MAILINATOR_API_TOKEN"), message -> {
    System.out.println(message.getId());
    return true; // Return false to stop after this message.
});
```

`stream` runs synchronously until the server closes the response or the callback
returns `false`. It skips pings and blank lines and delivers every message,
including messages grouped in an inbox payload. The connection closes on completion
or error; HTTP, parsing, and callback failures propagate to the caller.

The callback only runs when a message arrives. Returning `false` does not provide
a deadline while waiting for the first message. The client's 125-second idle read
timeout resets when data arrives, so periodic pings can keep a waiting call open.

If the server closes without a message, `execute` throws `NoSuchElementException`;
`stream` completes normally without invoking the callback.

#### Build tests

By default, most of the tests are skipped. 

##### Build with tests

Most of the tests require env variables with valid values. Visit tests source code and review `@EnabledIfEnvironmentVariable` annotated parts. The more env variables you set, the more tests are run.

* `MAILINATOR_TEST_API_TOKEN` - API tokens for authentication; basic requirement across many tests;see also https://manybrain.github.io/m8rdocs/#api-authentication
* `MAILINATOR_TEST_DOMAIN_PRIVATE` - private domain; visit https://www.mailinator.com/
* `MAILINATOR_TEST_INBOX_TEST` - some already existing inbox within the private domain
* `MAILINATOR_TEST_PHONE_NUMBER` - associated phone number within the private domain; see also https://manybrain.github.io/m8rdocs/#fetch-an-sms-messages
* `MAILINATOR_TEST_MESSAGE_WITH_ATTACHMENT_ID` - existing message id within inbox (see above) within private domain (see above); see also https://manybrain.github.io/m8rdocs/#fetch-message
* `MAILINATOR_TEST_ATTACHMENT_ID` - existing message id within inbox (see above) within private domain (see above); see also https://manybrain.github.io/m8rdocs/#fetch-message
* `MAILINATOR_TEST_DELETE_DOMAIN` - don't use it unless you are 100% sure what you are doing
* `MAILINATOR_TEST_WEBHOOKTOKEN_PRIVATEDOMAIN` - private domain for webhook token
* `MAILINATOR_TEST_WEBHOOKTOKEN_CUSTOMSERVICE` - custom service for webhook token
* `MAILINATOR_TEST_AUTH_SECRET` - authenticator secret
* `MAILINATOR_TEST_AUTH_ID` - authenticator id
* `MAILINATOR_TEST_WEBHOOK_INBOX` - inbox for webhook
* `MAILINATOR_TEST_WEBHOOK_CUSTOMSERVICE` - custom service for webhook

##### Live streaming smoke test

Create a local `.env` from `.env.example` if you do not already have one. Fill in
`MAILINATOR_TEST_API_TOKEN` and `MAILINATOR_TEST_DOMAIN_PRIVATE`, choose a dedicated
test inbox with `MAILINATOR_TEST_INBOX_TEST`, and set
`MAILINATOR_TEST_ENABLE_STREAM=1`. Keep values quoted as shown in the template.
`.env` is ignored by Git; `.env.example` contains no credentials.

Maven does not read `.env` automatically. From the checkout containing your `.env`,
load it into the shell and run one streaming test at a time:

```sh
set -a
. ./.env
set +a

mvn -Dtest=GetStreamDomainMessagesRequestTest -Dsurefire.timeout=120 test
mvn -Dtest=GetStreamInboxMessagesRequestTest -Dsurefire.timeout=120 test
```

While each command is waiting, send a new, non-sensitive email to
`MAILINATOR_TEST_INBOX_TEST@MAILINATOR_TEST_DOMAIN_PRIVATE`, substituting your
configured values. Streaming waits for new arrivals; old inbox messages do not
trigger it. Send a fresh message for each test. The domain test accepts a message
in any inbox of the configured domain; the inbox test watches only the named inbox.

Each command should pass promptly after delivery. `surefire.timeout=120` bounds
the forked test JVM so pings cannot keep the smoke test running indefinitely.
HTTP 500 responses are failures to investigate, not successful or skipped checks.
These two live tests check first-message return; the offline `StreamMessages*Test`
suite covers multiple-message callbacks, cancellation, and response cleanup.

#### Release and deploy to maven central

`mvn -B -Psign release:prepare release:perform deploy`
