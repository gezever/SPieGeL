package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.mapper.ResourceMapper;
import be.vlaanderen.omgeving.spiegel.model.AccessLevel;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ETag;

/** Feature 013: the terms of a vocabulary depend on the URI that its document has in the data. */
class EntityTagOfDocumentTest {

  private static final String HERE = "https://test.example.org/ns/model";

  @Test
  @DisplayName("013 AC-3.3 other terms have another entity tag")
  void dependsOnDocumentInData() {
    assertThat(tag("https://data.example.org/ns/model")).isNotEqualTo(tag(HERE));
    assertThat(tag("https://data.example.org/ns/model"))
        .isNotEqualTo(tag("https://other.example.org/ns/model"));
  }

  private static ETag tag(String documentInData) {
    var resource =
        ResourceMapper.toResource(
            "https://data.example.org/id/ontology/model",
            HERE,
            documentInData,
            Map.of(),
            "example.vocabulary",
            List.of());
    return EntityTag.of("1", AccessLevel.PUBLIC, resource, "default", Format.TURTLE, "1");
  }
}
