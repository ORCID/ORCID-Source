package org.orcid.api.identifiers;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.GenericEntity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.apache.commons.lang3.StringEscapeUtils;
import org.glassfish.jersey.message.XmlHeader;
import org.orcid.api.identifiers.delegator.IdentifierApiServiceDelegator;
import org.orcid.core.api.OrcidApiConstants;
import org.orcid.pojo.IdentifierType;
import org.springframework.stereotype.Component;

@Component
@Path("/v{version: 2.0|2.1|3.0}" + OrcidApiConstants.IDENTIFIER_PATH)
public class IdentifierApiServiceImpl {

  public final String xmllocation = "<?xml-stylesheet type=\"text/xsl\" href=\"../static/identifierTypes.xsl\"?>";
  
  private IdentifierApiServiceDelegator serviceDelegator;
  
  public void setServiceDelegator(IdentifierApiServiceDelegator serviceDelegator) {
      this.serviceDelegator = serviceDelegator;
  }
  
  /**
   * @return Available external-id types in the ORCID registry, rendered as
   *         an HTML table (same format as static/identifierTypes.xsl)
   */
  @GET
  @Produces(MediaType.TEXT_HTML)
  @Path("")
  public Response viewIdentifierTypes(@QueryParam("locale") String locale) {
      Response response = serviceDelegator.getIdentifierTypes(normalizeLocale(locale));
      if (response.getStatus() != Response.Status.OK.getStatusCode()) {
          return response;
      }
      String html = buildHtml(extractTypes(response.getEntity()));
      return Response.ok(html, MediaType.TEXT_HTML_TYPE.withCharset(StandardCharsets.UTF_8.name())).build();
  }

  /**
   * @return Available external-id types in the ORCID registry as JSON or XML
   */
  @GET
  @Produces(value = { MediaType.APPLICATION_JSON, MediaType.APPLICATION_XML })
  @Path("")
  @XmlHeader(xmllocation)
  public Response viewIdentifierTypesData(@QueryParam("locale") String locale) {
      return serviceDelegator.getIdentifierTypes(normalizeLocale(locale));
  }

  private String normalizeLocale(String locale) {
      return (locale == null || locale.isEmpty()) ? "en" : locale;
  }

  private List<IdentifierType> extractTypes(Object entity) {
      if (entity instanceof GenericEntity) {
          entity = ((GenericEntity<?>) entity).getEntity();
      }
      List<IdentifierType> types = new ArrayList<>();
      if (entity instanceof Collection) {
          for (Object o : (Collection<?>) entity) {
              if (o instanceof IdentifierType) {
                  types.add((IdentifierType) o);
              }
          }
      }
      return types;
  }

  private String buildHtml(List<IdentifierType> types) {
      types.sort(Comparator.comparing(IdentifierType::getName, Comparator.nullsFirst(Comparator.naturalOrder())));
      StringBuilder sb = new StringBuilder();
      sb.append("<html>\n<body>\n<h2>ORCID identifier types</h2>\n");
      sb.append("<table border=\"1\">\n");
      sb.append("<tr><th>Name</th><th>Description</th><th>Resolution Prefix</th><th>Case sensitive</th><th>Primary use</th></tr>\n");
      for (IdentifierType type : types) {
          sb.append("<tr>");
          appendCell(sb, type.getName());
          appendCell(sb, type.getDescription());
          appendCell(sb, type.getResolutionPrefix());
          appendCell(sb, type.getCaseSensitive());
          appendCell(sb, type.getPrimaryUse());
          sb.append("</tr>\n");
      }
      sb.append("</table>\n</body>\n</html>");
      return sb.toString();
  }

  private void appendCell(StringBuilder sb, Object value) {
      sb.append("<td>");
      if (value != null) {
          sb.append(StringEscapeUtils.escapeHtml4(String.valueOf(value)));
      }
      sb.append("</td>");
  }

}