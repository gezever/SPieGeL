package be.vlaanderen.omgeving.spiegel;

import java.net.http.HttpResponse;
import java.util.List;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFLanguages;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.vocabulary.DCTerms;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.apache.jena.vocabulary.SKOS;

/** Resources with large properties, for the tests of feature 004. */
final class Lists {

  static final String ID = "https://data.example.org/id/";
  static final String DOC = "https://data.example.org/doc/";
  static final String EX = "https://example.org/ns/";
  static final String HYDRA = "http://www.w3.org/ns/hydra/core#";
  static final String LID = EX + "lid";
  static final String DEEL = EX + "deel";

  private Lists() {}

  static void addTo(Model data) {
    collection(data, "groot", LID, 250);
    collection(data, "rond", LID, 200);
    collection(data, "bewaard", LID, 200);
    collection(data, "precies", LID, 100);
    collection(data, "klein", DEEL, 5);
    collection(data, "enkel", DEEL, 2);

    // Several large properties, one of them with few values
    collection(data, "veel", LID, 3);
    collection(data, "veel", DEEL, 5);
    collection(data, "veel", SKOS.member.getURI(), 4);

    // The same, for the levels of the configuration: the cache is shared
    collection(data, "niveau", DEEL, 5);
    collection(data, "niveau", SKOS.member.getURI(), 4);

    // Values that are no resources, and a large property of something else
    Resource mixed = collection(data, "gemengd", DEEL, 3);
    Property part = data.createProperty(DEEL);
    mixed
        .addProperty(part, "a text")
        .addLiteral(part, 42)
        .addProperty(part, data.createResource().addProperty(part, member(data, 7)));
    mixed.addProperty(data.createProperty(EX, "adres"), manyParts(data, data.createResource()));
    mixed.addProperty(
        data.createProperty(EX, "naast"), manyParts(data, data.createResource(ID + "ander/1")));

    // Only values of a large property
    data.createResource(ID + "collectie/kaal").addProperty(part, member(data, 1));
  }

  /** A resource with 50,000 members, which have no labels. */
  static void addHugeTo(Model data) {
    Resource huge = data.createResource(ID + "collectie/reus").addProperty(RDFS.label, "reus");
    Property member = data.createProperty(LID);
    for (int i = 0; i < 50_000; i++) {
      huge.addProperty(member, data.createResource(ID + "stuk/" + i));
    }
  }

  private static Resource manyParts(Model data, Resource resource) {
    for (int i = 1; i <= 4; i++) {
      resource.addProperty(data.createProperty(DEEL), member(data, i));
    }
    return resource;
  }

  private static Resource collection(Model data, String name, String property, int members) {
    Resource collection =
        data.createResource(ID + "collectie/" + name).addProperty(RDFS.label, name, "nl");
    for (int i = 1; i <= members; i++) {
      collection.addProperty(data.createProperty(property), member(data, i));
    }
    return collection;
  }

  /** The numbers have three digits, so that their order is that of the IRIs. */
  private static Resource member(Model data, int number) {
    return data.createResource(memberUri(number))
        .addProperty(RDF.type, data.createResource(EX + "Dossier"))
        .addProperty(RDFS.label, "Dossier " + number, "nl")
        .addProperty(RDFS.label, "File " + number, "en")
        .addProperty(SKOS.prefLabel, "Label " + number)
        .addProperty(DCTerms.title, "Title " + number)
        .addProperty(data.createProperty(EX, "note"), "not in a list");
  }

  static String memberUri(int number) {
    return ID + "dossier/%03d".formatted(number);
  }

  /** Reads a response in any of the RDF formats. */
  static Model model(HttpResponse<String> response) {
    Model model = ModelFactory.createDefaultModel();
    String type = Http.header(response, "Content-Type");
    Lang lang = type.endsWith("json") && !type.contains("rdf") ? Lang.JSONLD : null;
    RDFParser.fromString(
            response.body(), lang != null ? lang : RDFLanguages.contentTypeToLang(type))
        .base("https://base.example/")
        .parse(model);
    return model;
  }

  /** The IRIs that are values of a property, in no order. */
  static List<String> values(Model model, String subject, String property) {
    return model
        .listObjectsOfProperty(model.createResource(subject), model.createProperty(property))
        .filterKeep(value -> value.isURIResource())
        .mapWith(value -> value.asResource().getURI())
        .toList();
  }
}
