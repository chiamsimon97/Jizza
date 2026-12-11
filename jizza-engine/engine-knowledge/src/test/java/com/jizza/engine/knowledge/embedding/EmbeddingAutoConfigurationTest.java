package com.jizza.engine.knowledge.embedding;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class EmbeddingAutoConfigurationTest {

  @Test
  void autoUsesTheEndpointWhenItAnswers() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/v1/embeddings", exchange -> {
      byte[] out = "{\"data\":[{\"embedding\":[1.0,0.0]}]}".getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(200, out.length);
      exchange.getResponseBody().write(out);
      exchange.close();
    });
    server.start();
    try {
      EmbeddingProperties props = new EmbeddingProperties();
      props.getOpenaiCompatible().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
      EmbeddingProvider provider = new EmbeddingAutoConfiguration().embeddingProvider(props);

      assertThat(provider.semantic()).isTrue();
      var status = EmbeddingAutoConfiguration.status(provider, props);
      assertThat(status.byMeaning()).isTrue();
      assertThat(status.model()).isEqualTo("nomic-embed-text");
    } finally {
      server.stop(0);
    }
  }

  @Test
  void autoFallsBackToWordsAndSaysHowToTurnMeaningOn() {
    EmbeddingProperties props = new EmbeddingProperties();
    props.getOpenaiCompatible().setBaseUrl("http://127.0.0.1:9/v1");
    props.getOpenaiCompatible().setProbeTimeout(Duration.ofMillis(500));
    EmbeddingProvider provider = new EmbeddingAutoConfiguration().embeddingProvider(props);

    assertThat(provider).isInstanceOf(LocalHashingEmbeddingProvider.class);
    var status = EmbeddingAutoConfiguration.status(provider, props);
    assertThat(status.byMeaning()).isFalse();
    assertThat(status.note()).contains("ollama pull nomic-embed-text");
  }

  @Test
  void localStaysLocalAndSaysItIsSwitchedOff() {
    EmbeddingProperties props = new EmbeddingProperties();
    props.setProvider("local");
    EmbeddingProvider provider = new EmbeddingAutoConfiguration().embeddingProvider(props);

    assertThat(provider.semantic()).isFalse();
    assertThat(EmbeddingAutoConfiguration.status(provider, props).note()).contains("switched off");
  }
}
