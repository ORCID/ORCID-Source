package org.orcid.core.manager.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Date;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.runners.MockitoJUnitRunner;
import org.orcid.core.manager.EncryptionManager;
import org.orcid.core.manager.PasswordResetLinkManager.TokenStatus;
import org.orcid.persistence.dao.PasswordResetLinkDao;
import org.orcid.persistence.jpa.entities.PasswordResetLinkEntity;

@RunWith(MockitoJUnitRunner.class)
public class PasswordResetLinkManagerImplTest {

    @Mock
    private PasswordResetLinkDao passwordResetLinkDao;

    @Mock
    private EncryptionManager encryptionManager;

    @InjectMocks
    private PasswordResetLinkManagerImpl passwordResetLinkManager;

    @Test
    public void issueLatestTokenPersistsOnlyFingerprint() throws Exception {
        when(encryptionManager.sha256Hash("new-token")).thenReturn("fingerprint");

        String token = passwordResetLinkManager.issueLatestToken("orcid", () -> "new-token");

        assertEquals("new-token", token);
        verify(passwordResetLinkDao).saveLatest("orcid", "fingerprint");
        verify(passwordResetLinkDao, never()).findForUpdate("orcid");
    }

    @Test
    public void issueLatestTokenIfCurrentSupersedesAndConsumesOnlyOnce() throws Exception {
        PasswordResetLinkEntity latest = new PasswordResetLinkEntity();
        latest.setTokenFingerprint("old-fingerprint");
        when(passwordResetLinkDao.findForUpdate("orcid")).thenReturn(latest);
        when(encryptionManager.sha256Hash("old-token")).thenReturn("old-fingerprint");
        when(encryptionManager.sha256Hash("new-token")).thenReturn("new-fingerprint");

        String replacement = passwordResetLinkManager.issueLatestTokenIfCurrent("orcid", "old-token", () -> "new-token");

        assertEquals("new-token", replacement);
        assertEquals("new-fingerprint", latest.getTokenFingerprint());
        assertTrue("Resend time is retained with the latest marker", latest.getLastResendAt() != null);
    }

    @Test
    public void issueLatestTokenIfCurrentRejectsSupersededOrRecentlyResentToken() throws Exception {
        PasswordResetLinkEntity latest = new PasswordResetLinkEntity();
        latest.setTokenFingerprint("newer-fingerprint");
        when(passwordResetLinkDao.findForUpdate("orcid")).thenReturn(latest);
        when(encryptionManager.sha256Hash("old-token")).thenReturn("old-fingerprint");

        assertNull(passwordResetLinkManager.issueLatestTokenIfCurrent("orcid", "old-token", () -> "replacement"));

        latest.setTokenFingerprint("old-fingerprint");
        latest.setLastResendAt(new Date());
        assertNull(passwordResetLinkManager.issueLatestTokenIfCurrent("orcid", "old-token", () -> "replacement"));
        verify(passwordResetLinkDao, never()).saveLatest("orcid", "replacement");
    }

    @Test
    public void consumeLatestTokenRejectsAlreadyUsedToken() throws Exception {
        PasswordResetLinkEntity latest = new PasswordResetLinkEntity();
        latest.setTokenFingerprint("fingerprint");
        latest.setUsed(true);
        when(passwordResetLinkDao.findForUpdate("orcid")).thenReturn(latest);
        when(passwordResetLinkDao.findLatest("orcid")).thenReturn(latest);
        when(encryptionManager.sha256Hash("token")).thenReturn("fingerprint");

        assertFalse(passwordResetLinkManager.consumeLatestToken("orcid", "token", () -> { }));
        assertEquals(TokenStatus.USED, passwordResetLinkManager.getTokenStatus("orcid", "token"));
    }

    @Test
    public void consumeLatestTokenExecutesPasswordUpdateWhileConsumingToken() throws Exception {
        PasswordResetLinkEntity latest = new PasswordResetLinkEntity();
        latest.setTokenFingerprint("fingerprint");
        when(passwordResetLinkDao.findForUpdate("orcid")).thenReturn(latest);
        when(encryptionManager.sha256Hash("token")).thenReturn("fingerprint");
        final boolean[] passwordUpdated = new boolean[1];

        assertTrue(passwordResetLinkManager.consumeLatestToken("orcid", "token", () -> passwordUpdated[0] = true));

        assertTrue(passwordUpdated[0]);
        assertTrue(latest.isUsed());
    }
}