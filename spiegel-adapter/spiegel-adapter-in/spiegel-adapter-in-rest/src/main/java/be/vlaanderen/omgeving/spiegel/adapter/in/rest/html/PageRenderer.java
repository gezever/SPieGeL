package be.vlaanderen.omgeving.spiegel.adapter.in.rest.html;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.stereotype.Component;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;

/**
 * Turns a page into HTML, in memory. An error thus never leaves half a page (AC-5.5 of feature
 * 005).
 */
@Component
class PageRenderer {

  private final ITemplateEngine templates;

  PageRenderer(ITemplateEngine templates) {
    this.templates = templates;
  }

  /**
   * @param template the name of the template
   * @param page what is on the page. The template finds it as {@code page}
   */
  byte[] render(String template, Frame frame, Record page) {
    Context context = new Context(Locale.forLanguageTag(frame.language()));
    context.setVariable("frame", frame);
    context.setVariable("page", page);
    return templates.process("spiegel/" + template, context).getBytes(StandardCharsets.UTF_8);
  }
}
