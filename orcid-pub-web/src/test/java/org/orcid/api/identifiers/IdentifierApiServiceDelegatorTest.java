package org.orcid.api.identifiers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import jakarta.ws.rs.core.GenericEntity;
import jakarta.ws.rs.core.Response;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.orcid.api.identifiers.delegator.IdentifierApiServiceDelegator;
import org.orcid.pojo.IdentifierType;
import org.springframework.test.util.ReflectionTestUtils;

public class IdentifierApiServiceDelegatorTest {

    private IdentifierApiServiceImpl service;

    @Mock
    private IdentifierApiServiceDelegator serviceDelegator;

    @Before
    public void init() {
        MockitoAnnotations.initMocks(this);
        service = new IdentifierApiServiceImpl();
        ReflectionTestUtils.setField(service, "serviceDelegator", serviceDelegator);
    }

    @SuppressWarnings("unchecked")
    private List<IdentifierType> getTypes(Response response) {
        return (List<IdentifierType>) response.getEntity();
    }
    
    @Test
    public void testviewIdentifierTypes() {
        IdentifierType doi = new IdentifierType();
        doi.setName("doi");
        doi.setDescription("doi: Digital object identifier");
        List<IdentifierType> mockedTypes = Collections.singletonList(doi);
        when(serviceDelegator.getIdentifierTypes("en")).thenReturn(Response.ok(mockedTypes).build());

        try (Response r = service.viewIdentifierTypesData(null)) {
            assertEquals(200, r.getStatus());
            List<IdentifierType> types = getTypes(r);
            boolean found = false;
            for (IdentifierType t : types) {
                if (t.getName().equals("doi")) {
                    assertEquals("doi: Digital object identifier", t.getDescription());
                    found = true;
                }
            }
            assertTrue("no description for DOI found", found);
        }
    }
    
    @Test
    public void testviewIdentifierTypesWithLocale() {
        IdentifierType doi = new IdentifierType();
        doi.setName("doi");
        doi.setDescription("doi: Identificador de objeto digital");
        List<IdentifierType> mockedTypes = Collections.singletonList(doi);
        when(serviceDelegator.getIdentifierTypes("es")).thenReturn(Response.ok(mockedTypes).build());

        try (Response r = service.viewIdentifierTypesData("es")) {
            assertEquals(200, r.getStatus());
            List<IdentifierType> types = getTypes(r);
            boolean found = false;
            for (IdentifierType t : types) {
                if (t.getName().equals("doi")) {
                    assertEquals("doi: Identificador de objeto digital", t.getDescription());
                    found = true;
                }
            }
            assertTrue("no description for DOI found", found);
        }
    }

    @Test
    public void testviewIdentifierTypesHtml() {
        IdentifierType doi = new IdentifierType();
        doi.setName("doi");
        doi.setDescription("doi: Digital <object> identifier");
        doi.setResolutionPrefix("https://doi.org/");
        doi.setCaseSensitive(false);
        doi.setPrimaryUse("work");
        IdentifierType arxiv = new IdentifierType();
        arxiv.setName("arxiv");
        List<IdentifierType> mockedTypes = Arrays.asList(doi, arxiv);
        GenericEntity<List<IdentifierType>> entity = new GenericEntity<List<IdentifierType>>(mockedTypes) {};
        when(serviceDelegator.getIdentifierTypes("en")).thenReturn(Response.ok(entity).build());

        try (Response r = service.viewIdentifierTypes(null)) {
            assertEquals(200, r.getStatus());
            String html = (String) r.getEntity();
            assertTrue(html.contains("<h2>ORCID identifier types</h2>"));
            assertTrue(html.contains("<th>Name</th><th>Description</th><th>Resolution Prefix</th><th>Case sensitive</th><th>Primary use</th>"));
            assertTrue(html.contains("<tr><td>doi</td><td>doi: Digital &lt;object&gt; identifier</td><td>https://doi.org/</td><td>false</td><td>work</td></tr>"));
            assertTrue("rows should be sorted by name", html.indexOf("<td>arxiv</td>") < html.indexOf("<td>doi</td>"));
        }
    }
}
