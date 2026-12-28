package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

import org.apache.catalina.core.StandardHost;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Makes Tomcat use {@link ProblemErrorReportValve}. */
@Configuration(proxyBeanMethods = false)
class TomcatErrorConfiguration {

  @Bean
  WebServerFactoryCustomizer<TomcatServletWebServerFactory> problemErrorReportValve(
      ObjectProvider<ErrorPages> pages) {
    return factory ->
        factory.addContextCustomizers(
            context -> {
              StandardHost host = (StandardHost) context.getParent();
              // With its name, Tomcat finds the one that is there, and creates none
              host.getPipeline().addValve(new ProblemErrorReportValve(pages));
              host.setErrorReportValveClass(ProblemErrorReportValve.class.getName());
            });
  }
}
