package be.vlaanderen.omgeving.spiegel.adapter.in.rest.configuration;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Languages;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.LinkTarget;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.html.Text;
import java.util.List;
import java.util.Map;
import org.apache.jena.graph.Graph;

/**
 * What the pages of a tenant need besides its data.
 *
 * @param names the name of the tenant, once or per language; at least one
 * @param languages the languages in which the tenant prefers labels
 * @param prefixes the namespaces by their prefix, to shorten the IRI of a property without a label
 * @param labels the labels from files, those of the tenant before the shared ones
 * @param links where links to the IRIs in the data lead. A vocabulary also finds its terms with it
 * @param version identifies the values of all the above. It is part of the entity tag of a page
 */
public record PageConfiguration(
    List<Text> names,
    Languages languages,
    Map<String, String> prefixes,
    List<Graph> labels,
    LinkTarget links,
    String version) {

  public PageConfiguration {
    names = List.copyOf(names);
    prefixes = Map.copyOf(prefixes);
    labels = List.copyOf(labels);
  }
}
