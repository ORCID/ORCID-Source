package org.orcid.core.manager.impl;

import java.security.NoSuchAlgorithmException;
import java.util.Date;

import com.nimbusds.jose.JOSEException;
import jakarta.annotation.Resource;

import org.orcid.core.manager.EncryptionManager;
import org.orcid.core.manager.PasswordResetLinkManager;
import org.orcid.persistence.dao.PasswordResetLinkDao;
import org.orcid.persistence.jpa.entities.PasswordResetLinkEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class PasswordResetLinkManagerImpl implements PasswordResetLinkManager {

    private static final long RESEND_COOLDOWN_MILLIS = 60_000L;

    @Resource
    private PasswordResetLinkDao passwordResetLinkDao;

    @Resource
    private EncryptionManager encryptionManager;

    @Override
    @Transactional
    public String issueLatestToken(String orcid, TokenFactory tokenFactory) throws JOSEException {
        String token = tokenFactory.create();
        passwordResetLinkDao.saveLatest(orcid, fingerprint(token));
        return token;
    }

    @Override
    @Transactional
    public String issueLatestTokenIfCurrent(String orcid, String currentToken, TokenFactory tokenFactory) throws JOSEException {
        PasswordResetLinkEntity latest = passwordResetLinkDao.findForUpdate(orcid);
        if (latest == null || latest.isUsed() || !fingerprint(currentToken).equals(latest.getTokenFingerprint())) {
            return null;
        }
        Date lastResendAt = latest.getLastResendAt();
        if (lastResendAt != null && System.currentTimeMillis() - lastResendAt.getTime() < RESEND_COOLDOWN_MILLIS) {
            return null;
        }

        String token = tokenFactory.create();
        latest.setTokenFingerprint(fingerprint(token));
        latest.setLastResendAt(new Date());
        return token;
    }

    @Override
    @Transactional(readOnly = true)
    public TokenStatus getTokenStatus(String orcid, String token) {
        PasswordResetLinkEntity latest = passwordResetLinkDao.findLatest(orcid);
        if (latest == null || !fingerprint(token).equals(latest.getTokenFingerprint())) {
            return TokenStatus.SUPERSEDED;
        }
        return latest.isUsed() ? TokenStatus.USED : TokenStatus.ACTIVE;
    }

    @Override
    @Transactional
    public boolean consumeLatestToken(String orcid, String token, TokenAction action) {
        PasswordResetLinkEntity latest = passwordResetLinkDao.findForUpdate(orcid);
        if (latest == null || !fingerprint(token).equals(latest.getTokenFingerprint())) {
            return false;
        }
        if (latest.isUsed()) {
            return false;
        }
        latest.setUsed(true);
        action.execute();
        return true;
    }

    private String fingerprint(String token) {
        try {
            return encryptionManager.sha256Hash(token);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Unable to fingerprint password reset token", e);
        }
    }
}