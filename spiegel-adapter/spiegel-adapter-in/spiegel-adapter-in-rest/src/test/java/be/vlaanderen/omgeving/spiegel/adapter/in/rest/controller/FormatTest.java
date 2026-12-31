package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration.PathTemplate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class FormatTest {

  @ParameterizedTest
  @EnumSource
  @DisplayName("Feature 009, AC-4.6 the check of the configuration knows every format suffix")
  void configurationKnowsSuffix(Format format) {
    assertThat(PathTemplate.FORMAT_SUFFIX.matcher("a" + format.suffix()).replaceFirst(""))
        .isEqualTo("a");
  }
}
