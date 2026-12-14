package org.orcid.core.manager;

import com.nimbusds.jose.JOSEException;

public interface PasswordResetLinkManager {

    enum TokenStatus {
        ACTIVE,
        USED,
        SUPERSEDED
    }

    @FunctionalInterface
    interface TokenFactory {
        String create() throws JOSEException;
    }

    @FunctionalInterface
    interface TokenAction {
        void execute();
    }

    String issueLatestToken(String orcid, TokenFactory tokenFactory) throws JOSEException;

    String issueLatestTokenIfCurrent(String orcid, String currentToken, TokenFactory tokenFactory) throws JOSEException;

    TokenStatus getTokenStatus(String orcid, String token);

    boolean consumeLatestToken(String orcid, String token, TokenAction action);
}