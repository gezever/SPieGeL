package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.jena.graph.Graph;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LabelFilesTest {

  private static final String LABEL =
      "<https://example.org/%s> <http://www.w3.org/2000/01/rdf-schema#label> \"%s\"@nl .";

  private final List<String> violations = new ArrayList<>();

  @Test
  @DisplayName("AC-8.4 all label files together, without what is no label")
  void readsLabels() {
    Graph labels =
        read(
            Map.of(
                "a.ttl",
                LABEL.formatted("a", "A") + LABEL.formatted("a", "A").replace("label", "comment"),
                "b.ttl",
                LABEL.formatted("b", "B")));

    assertThat(violations).isEmpty();
    assertThat(labels.stream().map(triple -> triple.getObject().getLiteralLexicalForm()))
        .containsExactlyInAnyOrder("A", "B");
  }

  @Test
  @DisplayName("AC-8.5 every file that is wrong is named, with the line")
  void namesFaultyFiles() {
    read(Map.of("a.ttl", "\n<https://example.org/a> .", "b.rdf", "<rdf/>", "c.ttl", "<html>"));

    assertThat(violations)
        .hasSize(3)
        .satisfiesExactly(
            a -> assertThat(a).startsWith("a.ttl: not Turtle: [line: 2"),
            b -> assertThat(b).isEqualTo("b.rdf: the name does not end in .ttl"),
            c -> assertThat(c).startsWith("c.ttl: not Turtle: "));
  }

  @Test
  @DisplayName("AC-8.5 a folder without files is probably a mistake")
  void refusesNoFiles() {
    read(Map.of());

    assertThat(violations).containsExactly("there is no label file");
  }

  private Graph read(Map<String, String> files) {
    return LabelFiles.read(files, violations::add);
  }
}
