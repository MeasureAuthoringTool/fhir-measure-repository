package gov.cms.madie.registry;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

import de.bwaldvogel.mongo.MongoServer;
import de.bwaldvogel.mongo.backend.memory.MemoryBackend;
import de.bwaldvogel.mongo.bson.Document;
import io.netty.channel.Channel;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RegistryServiceApplicationTest {

    private static final MongoServer mongoServer = new MongoServer(new MemoryBackend() {
        @Override
        public Document handleCommand(Channel channel, String databaseName, String command, Document query) {
            // The in-memory server predates the hello alias used by Spring Boot's health check.
            return super.handleCommand(channel, databaseName, command.equals("hello") ? "isMaster" : command, query);
        }
    });
    private static final InetSocketAddress mongoAddress = mongoServer.bind();

    @LocalServerPort
    private int port;

    @Autowired
    private MongoDatabaseFactory mongoDatabaseFactory;

    @DynamicPropertySource
    static void configureMongo(DynamicPropertyRegistry registry) {
        registry.add("REGISTRY_MONGODB_URI", () -> "mongodb://localhost:" + mongoAddress.getPort()
                + "/anotherDatabase?serverSelectionTimeoutMS=500");
    }

    @AfterAll
    static void stopMongo() {
        mongoServer.shutdown();
    }

    @Test
    void reportsHealthForConfiguredRegistryDatabase() throws Exception {
        // given
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/actuator/health"))
                .header("Accept", "application/json")
                .GET()
                .build();

        // when
        HttpResponse<String> healthyResponse = client.send(request, HttpResponse.BodyHandlers.ofString());

        // then
        assertThat(mongoDatabaseFactory.getMongoDatabase().getName(), is("fmrRegistry"));
        assertThat(healthyResponse.statusCode(), is(200));
        assertThat(healthyResponse.body(), containsString("\"status\":\"UP\""));
        assertThat(healthyResponse.body(), not(containsString("\"components\"")));

        // given
        mongoServer.shutdown();

        // when
        HttpResponse<String> unhealthyResponse = client.send(request, HttpResponse.BodyHandlers.ofString());

        // then
        assertThat(unhealthyResponse.statusCode(), is(503));
        assertThat(unhealthyResponse.body(), containsString("\"status\":\"DOWN\""));
        assertThat(unhealthyResponse.body(), not(containsString("\"components\"")));
    }
}
