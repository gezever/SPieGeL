package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LanguagesTest {

  @ParameterizedTest
  @CsvSource({
    "nl, true",
    "nl-BE, true",
    "zh-Hant-TW, true",
    "gsw, true",
    "'', false",
    "dutch, false",
    "false, false",
    "n, false",
    "nl_BE, false",
    "nl-, false",
    "x-private, false"
  })
  @DisplayName("AC-8.5 a language tag has the form of BCP 47")
  void recognisesTags(String tag, boolean valid) {
    assertThat(Languages.isTag(tag)).isEqualTo(valid);
  }

  @ParameterizedTest
  @CsvSource({"nl en, nl", "en nl, en", "fr nl, nl", "nl-BE, nl", "fr de, en", "EN, en"})
  @DisplayName("AC-8.2 SPieGeL speaks the first language of the domain that it knows, or English")
  void choosesSpokenLanguage(String tags, String spoken) {
    assertThat(new Languages(List.of(tags.split(" "))).spoken()).isEqualTo(spoken);
  }

  @ParameterizedTest
  @CsvSource({
    "nl en, en nl -, nl",
    "nl en, fr en -, en",
    "nl en, fr de -, -",
    "nl en, fr de, de",
    "nl en, nl-BE en, nl-BE",
    "nl en, nl-BE nl, nl",
    "nl en, NL en, NL",
    "nl nl-BE, nl-NL nl-BE, nl-NL",
    "nl en, nlx en, en",
    "nl-BE en, nl en, en"
  })
  @DisplayName("AC-2.1 the first language of the domain, then none, then any other")
  void choosesBestText(String tags, String available, String chosen) {
    List<Text> texts =
        Arrays.stream(available.split(" "))
            .map(language -> new Text("text", language.equals("-") ? null : language))
            .toList();

    Languages languages = new Languages(List.of(tags.split(" ")));

    assertThat(languages.best(texts))
        .contains(new Text("text", chosen.equals("-") ? null : chosen));
    assertThat(languages.best(texts.reversed())).isEqualTo(languages.best(texts));
  }

  @Test
  @DisplayName("AC-2.1 there is no best of nothing")
  void hasNothingToChoose() {
    assertThat(new Languages(List.of("nl")).best(List.of())).isEmpty();
  }
}
