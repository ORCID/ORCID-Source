package org.orcid.frontend.web.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.io.InputStream;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public class PasswordResetSecurityConfigTest {

    private static final String SECURITY_NAMESPACE = "http://www.springframework.org/schema/security";
    private static final String ANONYMOUS = "IS_AUTHENTICATED_ANONYMOUSLY";

    @Test
    public void resendEndpointIsAnonymousAndOtherPostRequestsRemainProtected() throws Exception {
        Element frontendChain = getFrontendSecurityChain();

        assertEquals(ANONYMOUS, getFirstMatchingAccess(frontendChain, "/reset-password-email-resend.json", "POST"));
        assertEquals(ANONYMOUS, getFirstMatchingAccess(frontendChain, "/reset-password-email-resend.json?source=recovery", "POST"));
        assertEquals("ROLE_USER", getFirstMatchingAccess(frontendChain, "/unrelated-protected.json", "POST"));

        NodeList csrf = frontendChain.getElementsByTagNameNS(SECURITY_NAMESPACE, "csrf");
        assertEquals(1, csrf.getLength());
        assertEquals("", ((Element) csrf.item(0)).getAttribute("disabled"));
    }

    private Element getFrontendSecurityChain() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);

        try (InputStream securityConfig = getClass().getResourceAsStream("/orcid-frontend-security.xml")) {
            assertNotNull(securityConfig);
            Document document = factory.newDocumentBuilder().parse(securityConfig);
            NodeList chains = document.getElementsByTagNameNS(SECURITY_NAMESPACE, "http");
            for (int i = 0; i < chains.getLength(); i++) {
                Element chain = (Element) chains.item(i);
                if ("regex".equals(chain.getAttribute("request-matcher")) && !chain.hasAttribute("pattern")) {
                    return chain;
                }
            }
        }
        throw new AssertionError("Default frontend security chain was not found");
    }

    private String getFirstMatchingAccess(Element chain, String requestUrl, String method) {
        NodeList rules = chain.getElementsByTagNameNS(SECURITY_NAMESPACE, "intercept-url");
        for (int i = 0; i < rules.getLength(); i++) {
            Element rule = (Element) rules.item(i);
            String ruleMethod = rule.getAttribute("method");
            if (!ruleMethod.isEmpty() && !ruleMethod.equals(method)) {
                continue;
            }
            if (Pattern.matches(rule.getAttribute("pattern"), requestUrl)) {
                return rule.getAttribute("access");
            }
        }
        return null;
    }
}