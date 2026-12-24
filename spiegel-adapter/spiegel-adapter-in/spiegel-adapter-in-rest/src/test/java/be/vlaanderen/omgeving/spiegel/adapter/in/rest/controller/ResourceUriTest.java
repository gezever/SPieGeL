package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ResourceUriTest {

  @ParameterizedTest
  @CsvSource({
    "https://data.imjv.example, /id/emissie, 5",
    "https://data.imjv.example, /ns, cbb",
    "https://data.imjv.example, /eli/besluit/2026, 1",
    "https://other.example, /emissie, 5#id",
    "https://other.example:8443, '', x",
    "https://other.example, /a, b?c=/d/e#/f"
  })
  @DisplayName("ADR 0031, decision 11: a URI is split into three parts, without loss")
  void splits(String namespace, String pad, String localid) {
    assertThat(ResourceUri.split(namespace + pad + "/" + localid))
        .isEqualTo(new ResourceUri(namespace, pad, localid));
  }
}
