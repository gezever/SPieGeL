package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ErrorTextsTest {

  @ParameterizedTest
  @ValueSource(strings = {"messages.properties", "messages_nl.properties"})
  @DisplayName("AC-5.2 (feature 005) every kind of problem has its texts in both languages")
  void hasTexts(String file) throws IOException {
    Properties texts = read(file);

    for (ProblemType type : ProblemType.values()) {
      for (String part : new String[] {"title", "text", "again"}) {
        assertThat(texts.getProperty("error." + type.id() + "." + part)).as(type.id()).isNotBlank();
      }
    }
  }

  @Test
  @DisplayName("AC-8.2 (feature 005) both languages have the same texts")
  void hasSameTexts() throws IOException {
    assertThat(read("messages_nl.properties").keySet())
        .isEqualTo(read("messages.properties").keySet());
  }

  private static Properties read(String file) throws IOException {
    Properties texts = new Properties();
    try (Reader reader =
        new InputStreamReader(
            ErrorTextsTest.class.getResourceAsStream("/" + file), StandardCharsets.UTF_8)) {
      texts.load(reader);
    }
    return texts;
  }
}
