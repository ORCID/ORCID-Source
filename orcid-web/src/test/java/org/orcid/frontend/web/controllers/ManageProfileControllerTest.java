package org.orcid.frontend.web.controllers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.internal.verification.VerificationModeFactory.times;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.datatype.XMLGregorianCalendar;

import com.nimbusds.jwt.JWTClaimsSet;
import org.apache.commons.lang3.StringUtils;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.*;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.junit.MockitoJUnitRunner;
import org.mockito.stubbing.Answer;
import org.orcid.core.aop.ProfileLastModifiedAspect;
import org.orcid.core.locale.LocaleManager;
import org.orcid.core.manager.impl.OrcidUrlManager;
import org.orcid.core.manager.BackupCodeManager;
import org.orcid.core.manager.EncryptionManager;
import org.orcid.core.manager.InstitutionalSignInManager;
import org.orcid.core.manager.PreferenceManager;
import org.orcid.core.manager.ProfileEntityCacheManager;
import org.orcid.core.manager.TwoFactorAuthenticationManager;
import org.orcid.core.manager.UserConnectionManager;
import org.orcid.core.manager.v3.AddressManager;
import org.orcid.core.manager.v3.BiographyManager;
import org.orcid.core.manager.v3.DelegateInvitationManager;
import org.orcid.core.manager.v3.EmailManager;
import org.orcid.core.manager.v3.GivenPermissionToManager;
import org.orcid.core.manager.v3.NotificationManager;
import org.orcid.core.manager.v3.OrcidSecurityManager;
import org.orcid.core.manager.v3.ProfileEmailDomainManager;
import org.orcid.core.manager.v3.ProfileEntityManager;
import org.orcid.core.manager.v3.ProfileHistoryEventManager;
import org.orcid.core.manager.v3.ProfileInterstitialFlagManager;
import org.orcid.core.manager.v3.RecordNameManager;
import org.orcid.core.utils.cache.redis.RedisClient;
import org.orcid.frontend.spring.session.redis.OrcidRedisIndexedSessionRepository;
import org.orcid.core.manager.v3.read_only.*;
import org.orcid.core.security.OrcidRoles;
import org.orcid.frontend.service.DisposableEmailsService;
import org.orcid.frontend.service.TrustedPartiesService;
import org.orcid.utils.alerting.SlackManager;
import org.orcid.jaxb.model.common_v2.Visibility;
import org.orcid.jaxb.model.v3.release.common.CreditName;
import org.orcid.persistence.jpa.entities.*;
import org.orcid.pojo.*;
import org.orcid.pojo.ajaxForm.*;
import org.orcid.utils.DateUtils;
import org.orcid.core.utils.v3.OrcidIdentifierUtils;
import org.orcid.frontend.email.RecordEmailSender;
import org.orcid.jaxb.model.v3.release.common.Source;
import org.orcid.jaxb.model.v3.release.common.SourceClientId;
import org.orcid.jaxb.model.v3.release.common.SourceName;
import org.orcid.jaxb.model.v3.release.record.*;
import org.orcid.jaxb.model.v3.release.record.Biography;
import org.orcid.jaxb.model.v3.release.record.Email;
import org.orcid.jaxb.model.v3.release.record.Emails;
import org.orcid.jaxb.model.v3.release.record.FamilyName;
import org.orcid.jaxb.model.v3.release.record.GivenNames;
import org.orcid.jaxb.model.v3.release.record.Name;
import org.orcid.jaxb.model.v3.release.record.Addresses;
import org.orcid.jaxb.model.v3.release.common.OrcidIdentifier;
import org.springframework.web.servlet.ModelAndView;
import org.apache.commons.codec.binary.Base64;

import org.orcid.test.TargetProxyHelper;
import org.orcid.utils.ExpiringLinkService;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * @author Declan Newman (declan) Date: 23/02/2012
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class ManageProfileControllerTest {

    private ManageProfileController controller;

    private static final String USER_ORCID = "0000-0000-0000-0001";
    private static final String DEPRECATED_USER_ORCID = "0000-0000-0000-0002";
    private static final String DEPRECATED_USER_ORCID_URL = "https://localhost:8443/0000-0000-0000-0002";
    private static final String USER_CREDIT_NAME = "Credit Name";
    private static final String TEST_TOKEN = "test.token.123";

    @Mock
    private ProfileEntityCacheManager mockProfileEntityCacheManager;

    @Mock
    private EncryptionManager mockEncryptionManager;

    @Mock
    private EmailManager mockEmailManager;

    @Mock
    private ProfileEmailDomainManagerReadOnly mockProfileEmailDomainManagerReadOnly;

    @Mock
    private ProfileEmailDomainManager mockProfileEmailDomainManager;

    @Mock
    private UserConnectionManager mockUserConnectionManager;

    @Mock
    private PreferenceManager mockPreferenceManager;

    @Mock
    private SlackManager mockSlackManager;

    @Mock
    private NotificationManager mockNotificationManager;

    @Mock
    private ProfileInterstitialFlagManagerReadOnly mockProfileInterstitialFlagManagerReadOnly;

    @Mock
    private ProfileInterstitialFlagManager mockProfileInterstitialFlagManager;

    @Mock
    private RedisClient mockRedisClient;

    @Mock
    private OrcidRedisIndexedSessionRepository mockSessionRepository;

    @Mock
    private TrustedPartiesService mockTrustedPartiesService;

    @Mock
    private InstitutionalSignInManager mockInstitutionalSignInManager;

    @Mock
    private AddressManager mockAddressManager;

    @Mock
    private BiographyManager mockBiographyManager;

    @Mock
    private RecordNameManager mockRecordNameManager;

    @Mock
    private OrcidUrlManager mockOrcidUrlManager;

    @Mock
    private LocaleManager mockLocaleManager;

    @Mock
    private ProfileEntityManager mockProfileEntityManager;

    @Mock
    private GivenPermissionToManager mockGivenPermissionToManager;

    @Mock
    private DelegateInvitationManager mockDelegateInvitationManager;

    @Mock
    private GivenPermissionToManagerReadOnly mockGivenPermissionToManagerReadOnly;

    @Mock
    private OrcidSecurityManager mockOrcidSecurityManager;

    @Mock
    private OrcidIdentifierUtils mockOrcidIdentifierUtils;

    @Mock
    private ProfileLastModifiedAspect profileLastModifiedAspect;

    @Mock
    private RecordNameManagerReadOnly mockRecordNameManagerReadOnlyV3;

    @Mock
    private TwoFactorAuthenticationManager twoFactorAuthenticationManager;

    @Mock
    private RecordEmailSender mockRecordEmailSender;

    @Mock
    private ProfileHistoryEventManager mockProfileHistoryEventManager;

    @Mock(name="profileEntityManagerReadOnlyV3")
    private ProfileEntityManagerReadOnly mockProfileEntityManagerReadOnly;

    @Mock(name="affiliationsManagerReadOnlyV3")
    private AffiliationsManagerReadOnly mockAffiliationsManagerReadOnly;

    @Mock
    private PersonalDetailsManagerReadOnly mockPersonalDetailsManagerReadOnly;

    @Mock
    private AddressManagerReadOnly mockAddressManagerReadOnly;

    @Mock
    private ProfileKeywordManagerReadOnly mockKeywordManagerReadOnly;

    @Mock
    private ResearcherUrlManagerReadOnly mockResearcherUrlManagerReadOnly;

    @Mock
    private ExternalIdentifierManagerReadOnly mockExternalIdentifierManagerReadOnly;

    @Mock
    private ExpiringLinkService mockExpiringLinkService;

    @Mock
    private BackupCodeManager mockBackupCodeManager;

    @Mock
    private DisposableEmailsService mockDisposableEmailsService;

    @Captor
    private ArgumentCaptor<EmailListChange> emailListChangeCaptor;

    @Before
    public void initMocks() throws Exception {
        controller = new ManageProfileController();
        MockitoAnnotations.initMocks(this);
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        TargetProxyHelper.injectIntoProxy(controller, "profileEntityCacheManager", mockProfileEntityCacheManager);
        TargetProxyHelper.injectIntoProxy(controller, "encryptionManager", mockEncryptionManager);
        TargetProxyHelper.injectIntoProxy(controller, "emailManager", mockEmailManager);
        TargetProxyHelper.injectIntoProxy(controller, "emailManagerReadOnly", mockEmailManager);
        TargetProxyHelper.injectIntoProxy(controller, "profileEmailDomainManagerReadOnly", mockProfileEmailDomainManagerReadOnly);
        TargetProxyHelper.injectIntoProxy(controller, "profileEmailDomainManager", mockProfileEmailDomainManager);
        TargetProxyHelper.injectIntoProxy(controller, "userConnectionManager", mockUserConnectionManager);
        TargetProxyHelper.injectIntoProxy(controller, "preferenceManager", mockPreferenceManager);
        TargetProxyHelper.injectIntoProxy(controller, "slackManager", mockSlackManager);
        TargetProxyHelper.injectIntoProxy(controller, "notificationManager", mockNotificationManager);
        TargetProxyHelper.injectIntoProxy(controller, "profileInterstitialFlagManagerReadOnly", mockProfileInterstitialFlagManagerReadOnly);
        TargetProxyHelper.injectIntoProxy(controller, "profileInterstitialFlagManager", mockProfileInterstitialFlagManager);
        TargetProxyHelper.injectIntoProxy(controller, "redisClient", mockRedisClient);
        TargetProxyHelper.injectIntoProxy(controller, "sessionRepository", mockSessionRepository);
        TargetProxyHelper.injectIntoProxy(controller, "trustedPartiesService", mockTrustedPartiesService);
        TargetProxyHelper.injectIntoProxy(controller, "institutionalSignInManager", mockInstitutionalSignInManager);
        TargetProxyHelper.injectIntoProxy(controller, "expiringLinkService", mockExpiringLinkService);
        TargetProxyHelper.injectIntoProxy(controller, "addressManager", mockAddressManager);
        TargetProxyHelper.injectIntoProxy(controller, "biographyManager", mockBiographyManager);
        TargetProxyHelper.injectIntoProxy(controller, "recordNameManager", mockRecordNameManager);
        TargetProxyHelper.injectIntoProxy(controller, "orcidUrlManager", mockOrcidUrlManager);
        TargetProxyHelper.injectIntoProxy(controller, "localeManager", mockLocaleManager);
        TargetProxyHelper.injectIntoProxy(controller, "profileEntityManager", mockProfileEntityManager);
        ((BaseController) controller).profileEntityManager = mockProfileEntityManager;
        TargetProxyHelper.injectIntoProxy(controller, "givenPermissionToManager", mockGivenPermissionToManager);
        TargetProxyHelper.injectIntoProxy(controller, "givenPermissionToManagerReadOnly", mockGivenPermissionToManagerReadOnly);
        TargetProxyHelper.injectIntoProxy(controller, "orcidSecurityManager", mockOrcidSecurityManager);
        TargetProxyHelper.injectIntoProxy(controller, "profileLastModifiedAspect", profileLastModifiedAspect);
        TargetProxyHelper.injectIntoProxy(controller, "recordNameManagerReadOnlyV3", mockRecordNameManagerReadOnlyV3);
        TargetProxyHelper.injectIntoProxy(controller, "twoFactorAuthenticationManager", twoFactorAuthenticationManager);
        TargetProxyHelper.injectIntoProxy(controller, "recordEmailSender", mockRecordEmailSender);
        TargetProxyHelper.injectIntoProxy(controller, "profileHistoryEventManager", mockProfileHistoryEventManager);
        TargetProxyHelper.injectIntoProxy(controller, "profileEntityManagerReadOnly", mockProfileEntityManagerReadOnly);
        TargetProxyHelper.injectIntoProxy(controller, "affiliationsManagerReadOnly", mockAffiliationsManagerReadOnly);
        TargetProxyHelper.injectIntoProxy(controller, "delegateInvitationManager", mockDelegateInvitationManager);
        TargetProxyHelper.injectIntoProxy(controller, "personalDetailsManagerReadOnly", mockPersonalDetailsManagerReadOnly);
        TargetProxyHelper.injectIntoProxy(controller, "addressManagerReadOnly", mockAddressManagerReadOnly);
        TargetProxyHelper.injectIntoProxy(controller, "keywordManagerReadOnly", mockKeywordManagerReadOnly);
        TargetProxyHelper.injectIntoProxy(controller, "researcherUrlManagerReadOnly", mockResearcherUrlManagerReadOnly);
        TargetProxyHelper.injectIntoProxy(controller, "externalIdentifierManagerReadOnly", mockExternalIdentifierManagerReadOnly);
        TargetProxyHelper.injectIntoProxy(controller, "expiringLinkService", mockExpiringLinkService);
        TargetProxyHelper.injectIntoProxy(controller, "redisClient", mockRedisClient);
        TargetProxyHelper.injectIntoProxy(controller, "backupCodeManager", mockBackupCodeManager);
        TargetProxyHelper.injectIntoProxy(controller, "disposableEmailsService", mockDisposableEmailsService);
        when(mockDisposableEmailsService.isDisposableEmail(anyString())).thenReturn(false);


        when(twoFactorAuthenticationManager.validateTwoFactorAuthForm(anyString(), any())).thenReturn(true);

        when(mockOrcidSecurityManager.isPasswordConfirmationRequired()).thenReturn(true);
        when(mockEncryptionManager.hashMatches(Mockito.anyString(), Mockito.anyString())).thenReturn(true);
        when(mockEncryptionManager.hashMatches(eq("invalid password"), Mockito.anyString())).thenReturn(false);
        when(mockProfileEntityManager.deprecateProfile(eq(DEPRECATED_USER_ORCID), eq(USER_ORCID), eq(ProfileEntity.USER_DRIVEN_DEPRECATION), Mockito.isNull())).thenReturn(true);
        when(mockProfileEntityManager.deprecateProfile(eq(DEPRECATED_USER_ORCID), eq(USER_ORCID), Mockito.anyString(), Mockito.anyString())).thenReturn(true);
        when(mockProfileEntityManager.deprecateProfile(Mockito.anyString(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString())).thenReturn(false);
        when(profileLastModifiedAspect.retrieveLastModifiedDate(anyString())).thenReturn(new Date());
        when(mockOrcidIdentifierUtils.buildOrcidIdentifier(Mockito.anyString())).thenAnswer(new Answer<OrcidIdentifier>() {

            @Override
            public OrcidIdentifier answer(InvocationOnMock invocation) throws Throwable {
                OrcidIdentifier result = new OrcidIdentifier();
                result.setPath(invocation.getArgument(0));
                return result;
            }

        });
        when(mockOrcidUrlManager.getPubBaseUrl()).thenReturn("https://orcid.org");

        when(mockLocaleManager.resolveMessage(Mockito.anyString(), any())).thenAnswer(new Answer<String>() {

            @Override
            public String answer(InvocationOnMock invocation) throws Throwable {
                return invocation.getArgument(0);
            }

        });

        when(mockProfileEntityCacheManager.retrieve(Mockito.anyString())).then(new Answer<ProfileEntity>() {
            @Override
            public ProfileEntity answer(InvocationOnMock invocation) throws Throwable {
                ProfileEntity entity = new ProfileEntity();
                entity.setId(invocation.getArgument(0));
                entity.setEncryptedPassword("password");
                return entity;
            }
        });

        when(mockEmailManager.getEmails(Mockito.anyString())).thenAnswer(new Answer<Emails>() {

            @Override
            public Emails answer(InvocationOnMock invocation) throws Throwable {
                Emails emails = new Emails();
                Email email1 = new Email();
                email1.setEmail(invocation.getArgument(0) + "_1@test.orcid.org");
                email1.setSource(new Source());
                email1.setVisibility(org.orcid.jaxb.model.v3.release.common.Visibility.PUBLIC);
                email1.setVerified(true);
                emails.getEmails().add(email1);

                Email email2 = new Email();
                email2.setEmail(invocation.getArgument(0) + "_2@test.orcid.org");
                email2.setSource(new Source());
                email2.getSource().setSourceName(new SourceName(USER_CREDIT_NAME));
                email2.setVisibility(org.orcid.jaxb.model.v3.release.common.Visibility.PUBLIC);
                email2.setVerified(true);
                emails.getEmails().add(email2);

                Email email3 = new Email();
                email3.setEmail(invocation.getArgument(0) + "_3@test.orcid.org");
                email3.setSource(new Source());
                email3.getSource().setSourceClientId(new SourceClientId(USER_ORCID));
                email3.setVisibility(org.orcid.jaxb.model.v3.release.common.Visibility.PUBLIC);
                email3.setVerified(false);
                emails.getEmails().add(email3);
                return emails;
            }

        });

        when(mockEmailManager.find(Mockito.anyString())).thenAnswer(new Answer<EmailEntity>() {

            @Override
            public EmailEntity answer(InvocationOnMock invocation) throws Throwable {
                String emailString = invocation.getArgument(0);
                String orcidString = emailString.substring(0, (emailString.indexOf("_")));
                EmailEntity email = new EmailEntity();
                email.setEmail(emailString);
                email.setVisibility(org.orcid.jaxb.model.common_v2.Visibility.PUBLIC.name());
                ProfileEntity entity = new ProfileEntity(orcidString);
                entity.setEncryptedPassword("password");
                email.setOrcid(orcidString);
                return email;
            }
        });

        when(mockGivenPermissionToManagerReadOnly.findByGiver(anyString(), anyLong())).thenAnswer(new Answer<List<DelegateForm>>(){

            @Override
            public List<DelegateForm> answer(InvocationOnMock invocation) throws Throwable {
                XMLGregorianCalendar now = DateUtils.convertToXMLGregorianCalendar(new Date());
                List<DelegateForm> list = new ArrayList<DelegateForm>();
                DelegateForm one = new DelegateForm();
                one.setGiverOrcid(new OrcidIdentifier(USER_ORCID));
                one.setReceiverOrcid(new OrcidIdentifier("0000-0000-0000-0004"));
                one.setReceiverName(Text.valueOf("Credit Name"));
                one.setApprovalDate(now);
                list.add(one);
                DelegateForm two = new DelegateForm();
                two.setGiverOrcid(new OrcidIdentifier(USER_ORCID));
                two.setReceiverOrcid(new OrcidIdentifier("0000-0000-0000-0005"));
                two.setReceiverName(Text.valueOf("Given Names Family Name"));
                two.setApprovalDate(now);
                list.add(two);
                return list;
            }

        });

        when(mockRecordNameManagerReadOnlyV3.fetchDisplayablePublicName(anyString())).thenAnswer(new Answer<String>() {

            @Override
            public String answer(InvocationOnMock invocation) throws Throwable {
                return invocation.getArgument(0) + " Given Names " + invocation.getArgument(0) + " Family Name";
            }

        });

        ProfileEntity u1 = new ProfileEntity(USER_ORCID);
        u1.setEncryptedPassword("password");

        when(mockProfileEntityManagerReadOnly.findByOrcid(eq(USER_ORCID))).thenReturn(u1);

        ProfileEntity u2 = new ProfileEntity(DEPRECATED_USER_ORCID);
        u2.setEncryptedPassword("password");

        when(mockProfileEntityManagerReadOnly.findByOrcid(eq(DEPRECATED_USER_ORCID))).thenReturn(u2);
    }

    @Test
    public void testChangePasswordKeepsCurrentSession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpSession session = new MockHttpSession();
        request.setSession(session);
        ChangePassword form = new ChangePassword();
        form.setOldPassword("old password");
        form.setPassword("A-long-unique-password-248!");
        form.setRetypedPassword("A-long-unique-password-248!");

        controller.changedPasswordJson(request, form);

        assertTrue(form.isSuccess());
        verify(mockSessionRepository).evictSessionsKeepCurrent(USER_ORCID, session.getId());
        verify(mockSessionRepository, Mockito.never()).evictSessionsForOrcid(USER_ORCID);
    }

    @Test
    public void testChangePasswordDoesNotEvictOnInvalidPassword() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        ChangePassword form = new ChangePassword();
        form.setOldPassword("invalid password");
        form.setPassword("A-long-unique-password-248!");
        form.setRetypedPassword("A-long-unique-password-248!");

        controller.changedPasswordJson(request, form);

        assertFalse(form.isSuccess());
        verify(mockSessionRepository, Mockito.never()).evictSessionsKeepCurrent(anyString(), any());
        verify(mockSessionRepository, Mockito.never()).evictSessionsForOrcid(anyString());
    }

    private void mocksForDeprecatedAccounts() {
        when(mockProfileEntityCacheManager.retrieve(eq(DEPRECATED_USER_ORCID))).then(new Answer<ProfileEntity>() {
            @Override
            public ProfileEntity answer(InvocationOnMock invocation) throws Throwable {
                ProfileEntity entity = new ProfileEntity();
                entity.setId(invocation.getArgument(0));

                // Mark it as deprecated
                entity.setDeprecatedDate(new Date());
                entity.setEncryptedPassword("password");
                return entity;
            }
        });

        when(mockEmailManager.find(eq("0000-0000-0000-0002_1@test.orcid.org"))).thenAnswer(new Answer<EmailEntity>() {

            @Override
            public EmailEntity answer(InvocationOnMock invocation) throws Throwable {
                String emailString = invocation.getArgument(0);
                String orcidString = emailString.substring(0, (emailString.indexOf("_")));
                EmailEntity email = new EmailEntity();
                email.setEmail(emailString);
                email.setVisibility(org.orcid.jaxb.model.common_v2.Visibility.PUBLIC.name());
                email.setOrcid(orcidString);
                return email;
            }
        });

        ProfileEntity p = new ProfileEntity(DEPRECATED_USER_ORCID);
        p.setEncryptedPassword("password");
        p.setDeprecatedDate(new Date());

        when(mockProfileEntityManagerReadOnly.findByOrcid(eq(DEPRECATED_USER_ORCID))).thenReturn(p);
    }

    private void mocksForDeactivatedAccounts() {
        when(mockProfileEntityCacheManager.retrieve(eq(DEPRECATED_USER_ORCID))).then(new Answer<ProfileEntity>() {
            @Override
            public ProfileEntity answer(InvocationOnMock invocation) throws Throwable {
                ProfileEntity entity = new ProfileEntity();
                entity.setId(invocation.getArgument(0));

                // Mark it as deactivated
                entity.setDeactivationDate(new Date());
                entity.setEncryptedPassword("password");
                return entity;
            }
        });

        when(mockEmailManager.find(eq("0000-0000-0000-0002_1@test.orcid.org"))).thenAnswer(new Answer<EmailEntity>() {

            @Override
            public EmailEntity answer(InvocationOnMock invocation) throws Throwable {
                String emailString = invocation.getArgument(0);
                String orcidString = emailString.substring(0, (emailString.indexOf("_")));
                EmailEntity email = new EmailEntity();
                email.setEmail(emailString);
                email.setVisibility(org.orcid.jaxb.model.common_v2.Visibility.PUBLIC.name());
                email.setOrcid(orcidString);
                return email;
            }
        });

        ProfileEntity p = new ProfileEntity(DEPRECATED_USER_ORCID);
        p.setEncryptedPassword("password");
        p.setDeactivationDate(new Date());

        when(mockProfileEntityManagerReadOnly.findByOrcid(eq(DEPRECATED_USER_ORCID))).thenReturn(p);
    }

    @Test
    public void testGetDelegates() {
        List<DelegateForm> list = controller.getDelegates();
        assertNotNull(list);
        assertEquals(2, list.size());
        boolean found1 = false, found2 = false;
        for (DelegateForm form : list) {
            assertNotNull(form);
            assertNotNull(form.getApprovalDate());
            assertEquals(USER_ORCID, form.getGiverOrcid().getPath());
            assertNotNull(form.getReceiverOrcid());
            if (form.getReceiverOrcid().getPath().equals("0000-0000-0000-0004")) {
                assertEquals("Credit Name", form.getReceiverName().getValue());
                found1 = true;
            } else {
                assertEquals("0000-0000-0000-0005", form.getReceiverOrcid().getPath());
                assertEquals("Given Names Family Name", form.getReceiverName().getValue());
                found2 = true;
            }
        }

        assertTrue(found1);
        assertTrue(found2);
    }

    @Test
    public void testGetDeprecateProfile() {
        DeprecateProfile deprecateProfile = controller.getDeprecateProfile();
        assertNotNull(deprecateProfile);
        assertNull(deprecateProfile.getPrimaryOrcid());
        assertNull(deprecateProfile.getPrimaryAccountName());
        assertNull(deprecateProfile.getPrimaryEmails());
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNull(deprecateProfile.getDeprecatingEmails());
        assertNull(deprecateProfile.getDeprecatingOrcid());
        assertNull(deprecateProfile.getPassword());
        assertTrue(deprecateProfile.getErrors().isEmpty());
    }

    @Test
    public void testValidateDeprecateProfileWithValidData() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));

        // Using email
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid(USER_ORCID);
        deprecateProfile.setDeprecatingOrcidOrEmail("0000-0000-0000-0002_1@test.orcid.org");
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNotNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getDeprecatingEmails());
        assertEquals("0000-0000-0000-0002", deprecateProfile.getDeprecatingOrcid());
        assertEquals("0000-0000-0000-0002 Given Names 0000-0000-0000-0002 Family Name", deprecateProfile.getDeprecatingAccountName());
        assertEquals(3, deprecateProfile.getDeprecatingEmails().size());
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_1@test.orcid.org"));
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_2@test.orcid.org"));
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_3@test.orcid.org"));

        assertEquals("0000-0000-0000-0001", deprecateProfile.getPrimaryOrcid());
        assertEquals("0000-0000-0000-0001 Given Names 0000-0000-0000-0001 Family Name", deprecateProfile.getPrimaryAccountName());
        assertNotNull(deprecateProfile.getPrimaryEmails());
        assertEquals(3, deprecateProfile.getPrimaryEmails().size());
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_1@test.orcid.org"));
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_2@test.orcid.org"));
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_3@test.orcid.org"));
        assertTrue(deprecateProfile.getErrors().isEmpty());

        // Using orcid
        deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNotNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getDeprecatingEmails());
        assertEquals("0000-0000-0000-0002", deprecateProfile.getDeprecatingOrcid());
        assertEquals("0000-0000-0000-0002 Given Names 0000-0000-0000-0002 Family Name", deprecateProfile.getDeprecatingAccountName());
        assertEquals(3, deprecateProfile.getDeprecatingEmails().size());
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_1@test.orcid.org"));
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_2@test.orcid.org"));
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_3@test.orcid.org"));


        assertEquals("0000-0000-0000-0001", deprecateProfile.getPrimaryOrcid());
        assertEquals("0000-0000-0000-0001 Given Names 0000-0000-0000-0001 Family Name", deprecateProfile.getPrimaryAccountName());
        assertNotNull(deprecateProfile.getPrimaryEmails());
        assertEquals(3, deprecateProfile.getPrimaryEmails().size());
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_1@test.orcid.org"));
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_2@test.orcid.org"));
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_3@test.orcid.org"));
        assertTrue(deprecateProfile.getErrors().isEmpty());

        // Using orcid URL
        deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID_URL);
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNotNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getDeprecatingEmails());
        assertEquals("0000-0000-0000-0002", deprecateProfile.getDeprecatingOrcid());
        assertEquals("0000-0000-0000-0002 Given Names 0000-0000-0000-0002 Family Name", deprecateProfile.getDeprecatingAccountName());
        assertEquals(3, deprecateProfile.getDeprecatingEmails().size());
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_1@test.orcid.org"));
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_2@test.orcid.org"));
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_3@test.orcid.org"));

        assertEquals("0000-0000-0000-0001", deprecateProfile.getPrimaryOrcid());
        assertEquals("0000-0000-0000-0001 Given Names 0000-0000-0000-0001 Family Name", deprecateProfile.getPrimaryAccountName());
        assertNotNull(deprecateProfile.getPrimaryEmails());
        assertEquals(3, deprecateProfile.getPrimaryEmails().size());
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_1@test.orcid.org"));
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_2@test.orcid.org"));
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_3@test.orcid.org"));

        assertTrue(deprecateProfile.getErrors().isEmpty());

        // Using orcid trim space
        deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID + " ");
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNotNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getDeprecatingEmails());
        assertEquals("0000-0000-0000-0002", deprecateProfile.getDeprecatingOrcid());
        assertEquals("0000-0000-0000-0002 Given Names 0000-0000-0000-0002 Family Name", deprecateProfile.getDeprecatingAccountName());

        assertEquals(3, deprecateProfile.getDeprecatingEmails().size());
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_1@test.orcid.org"));
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_2@test.orcid.org"));
        assertTrue(deprecateProfile.getDeprecatingEmails().contains("0000-0000-0000-0002_3@test.orcid.org"));


        assertEquals("0000-0000-0000-0001", deprecateProfile.getPrimaryOrcid());
        assertEquals("0000-0000-0000-0001 Given Names 0000-0000-0000-0001 Family Name", deprecateProfile.getPrimaryAccountName());
        assertNotNull(deprecateProfile.getPrimaryEmails());
        assertEquals(3, deprecateProfile.getPrimaryEmails().size());
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_1@test.orcid.org"));
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_2@test.orcid.org"));
        assertTrue(deprecateProfile.getPrimaryEmails().contains("0000-0000-0000-0001_3@test.orcid.org"));
        assertTrue(deprecateProfile.getErrors().isEmpty());
    }

    @Test
    public void testValidateDeprecateProfileWithInvalidDataBadCredentials() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));

        // Using email
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid(USER_ORCID);
        deprecateProfile.setDeprecatingOrcidOrEmail("0000-0000-0000-0002_1@test.orcid.org");
        deprecateProfile.setPassword("invalid password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("check_password_modal.incorrect_password", deprecateProfile.getErrors().get(0));

        // Using orcid
        deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("invalid password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("check_password_modal.incorrect_password", deprecateProfile.getErrors().get(0));
    }

    @Test
    public void testValidateDeprecateProfileWithInvalidDataAlreadyDeprecatedProfile() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));

        // Apply mocks
        mocksForDeprecatedAccounts();

        // Using orcid
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid(USER_ORCID);
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.already_deprecated", deprecateProfile.getErrors().get(0));

        // Using email
        deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail("0000-0000-0000-0002_1@test.orcid.org");
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.already_deprecated", deprecateProfile.getErrors().get(0));
    }

    @Test
    public void testValidateDeprecateProfileWithInvalidDataDeactivatedProfile() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));

        // Apply mocks
        mocksForDeactivatedAccounts();

        // Using orcid
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid(USER_ORCID);
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.already_deactivated", deprecateProfile.getErrors().get(0));

        // Using email
        deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail("0000-0000-0000-0002_1@test.orcid.org");
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.already_deactivated", deprecateProfile.getErrors().get(0));
    }

    @Test
    public void testValidateDeprecateProfileWithInvalidDataMatchingAccounts() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(DEPRECATED_USER_ORCID));

        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPrimaryOrcid(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.profile_matches_current", deprecateProfile.getErrors().get(0));
    }

    @Test
    public void testValidateDeprecateProfileWith2FAFailure() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));

        when(twoFactorAuthenticationManager.validateTwoFactorAuthForm(eq(DEPRECATED_USER_ORCID), any(DeprecateProfile.class))).thenReturn(false);

        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid(USER_ORCID);
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.validateDeprecateProfile(deprecateProfile);

        assertFalse(deprecateProfile.isSuccess());
        assertNull(deprecateProfile.getTwoFactorToken());
    }

    @Test
    public void testConfirmDeprecateProfile() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid(USER_ORCID);
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("password");
        deprecateProfile.setTwoFactorToken("token");

        when(mockRedisClient.get(DEPRECATED_USER_ORCID + "_two-factor-token")).thenReturn("token");
        when(mockProfileEntityManager.deprecateProfile(eq(DEPRECATED_USER_ORCID), eq(USER_ORCID),
                eq(ProfileEntity.USER_DRIVEN_DEPRECATION), any())).thenReturn(true);

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNotNull(deprecateProfile);
        assertTrue(deprecateProfile.getErrors().isEmpty());
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(eq(USER_ORCID), emailListChangeCaptor.capture());
        verify(mockSessionRepository).evictSessionsForOrcid(DEPRECATED_USER_ORCID);
    }

    @Test
    public void testConfirmDeprecateProfileInvalidToken() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid(USER_ORCID);
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("password");
        deprecateProfile.setTwoFactorToken("invalid-token");

        when(mockRedisClient.get(DEPRECATED_USER_ORCID + "_two-factor-token")).thenReturn("token");
        when(twoFactorAuthenticationManager.userUsing2FA(DEPRECATED_USER_ORCID)).thenReturn(true);

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNotNull(deprecateProfile);
        assertTrue(StringUtils.isBlank(deprecateProfile.getTwoFactorToken()));
    }

    @Test
    public void testConfirmDeprecateProfileCurrentProfileDeprecated() {
        ProfileEntity deprecatedEntity = new ProfileEntity();
        deprecatedEntity.setId("0000-0000-0000-0123");
        deprecatedEntity.setDeprecatedDate(new Date());
        when(mockProfileEntityCacheManager.retrieve("0000-0000-0000-0123")).thenReturn(deprecatedEntity);

        SecurityContextHolder.getContext().setAuthentication(getAuthentication("0000-0000-0000-0123"));
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid("0000-0000-0000-0123");
        deprecateProfile.setDeprecatingOrcidOrEmail("0000-0000-0000-0124");
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNotNull(deprecateProfile);
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.this_profile_deprecated", deprecateProfile.getErrors().get(0));
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(Mockito.anyString(), Mockito.any());
    }

    @Test
    public void testConfirmDeprecateProfileCurrentProfileDeactivated() {
        ProfileEntity deprecatedEntity = new ProfileEntity();
        deprecatedEntity.setId("0000-0000-0000-0123");
        deprecatedEntity.setDeactivationDate(new Date());
        when(mockProfileEntityCacheManager.retrieve("0000-0000-0000-0123")).thenReturn(deprecatedEntity);

        SecurityContextHolder.getContext().setAuthentication(getAuthentication("0000-0000-0000-0123"));
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid("0000-0000-0000-0123");
        deprecateProfile.setDeprecatingOrcidOrEmail("0000-0000-0000-0124");
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNotNull(deprecateProfile);
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.this_profile_deactivated", deprecateProfile.getErrors().get(0));
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(Mockito.anyString(), Mockito.any());
    }

    @Test
    public void testConfirmDeprecateProfileUnkownError() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid("0000-0000-0000-0003");
        deprecateProfile.setDeprecatingOrcidOrEmail("0000-0000-0000-0004");
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNotNull(deprecateProfile);
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.problem_deprecating", deprecateProfile.getErrors().get(0));
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(Mockito.anyString(), Mockito.any());
    }

    @Test
    public void testConfirmDeprecateProfileWithInvalidDataBadCredentials() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));

        // Using email
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid(USER_ORCID);
        deprecateProfile.setDeprecatingOrcidOrEmail("0000-0000-0000-0002_1@test.orcid.org");
        deprecateProfile.setPassword("invalid password");

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("check_password_modal.incorrect_password", deprecateProfile.getErrors().get(0));
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(Mockito.anyString(), Mockito.any());

        // Using orcid
        deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("invalid password");

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("check_password_modal.incorrect_password", deprecateProfile.getErrors().get(0));
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(Mockito.anyString(), Mockito.any());
    }

    @Test
    public void testConfirmDeprecateProfileWithInvalidDataAlreadyDeprecatedProfile() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        // Apply mocks
        mocksForDeprecatedAccounts();

        // Using orcid
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid(USER_ORCID);
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.already_deprecated", deprecateProfile.getErrors().get(0));
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(Mockito.anyString(), Mockito.any());

        // Using email
        deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail("0000-0000-0000-0002_1@test.orcid.org");
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.already_deprecated", deprecateProfile.getErrors().get(0));
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(Mockito.anyString(), Mockito.any());
    }

    @Test
    public void testConfirmDeprecateProfileWithInvalidDataDeactivatedProfile() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));

        // Apply mocks
        mocksForDeactivatedAccounts();

        // Using orcid
        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setPrimaryOrcid(USER_ORCID);
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.already_deactivated", deprecateProfile.getErrors().get(0));
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(Mockito.anyString(), Mockito.any());

        // Using email
        deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail("0000-0000-0000-0002_1@test.orcid.org");
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        assertEquals("deprecate_orcid.already_deactivated", deprecateProfile.getErrors().get(0));
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(Mockito.anyString(), Mockito.any());
    }

    @Test
    public void testConfirmDeprecateProfileWithInvalidDataMatchingAccounts() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(DEPRECATED_USER_ORCID));

        DeprecateProfile deprecateProfile = new DeprecateProfile();
        deprecateProfile.setDeprecatingOrcidOrEmail(DEPRECATED_USER_ORCID);
        deprecateProfile.setPrimaryOrcid(DEPRECATED_USER_ORCID);
        deprecateProfile.setPassword("password");

        deprecateProfile = controller.confirmDeprecateProfile(deprecateProfile);
        assertNull(deprecateProfile.getDeprecatingAccountName());
        assertNotNull(deprecateProfile.getErrors());
        assertEquals(1, deprecateProfile.getErrors().size());
        verify(mockRecordEmailSender, Mockito.times(0)).sendEmailListChangeEmail(Mockito.anyString(), Mockito.any());
        assertEquals("deprecate_orcid.profile_matches_current", deprecateProfile.getErrors().get(0));
    }


    @Test
    public void testStripHtmlFromNames() {
        RecordNameManager mockRecordNameManager = Mockito.mock(RecordNameManager.class);

        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        TargetProxyHelper.injectIntoProxy(controller, "recordNameManager", mockRecordNameManager);

        when(mockRecordNameManager.exists(Mockito.anyString())).thenReturn(true);

        NamesForm nf = new NamesForm();
        nf.setCreditName(Text.valueOf("<button onclick=\"alert('hello')\">Credit Name</button>"));
        nf.setGivenNames(Text.valueOf("<button onclick=\"alert('hello')\">Given Names</button>"));
        nf.setFamilyName(Text.valueOf("<button onclick=\"alert('hello')\">Family Name</button>"));
        nf.setVisibility(org.orcid.pojo.ajaxForm.Visibility.valueOf(Visibility.PUBLIC));
        nf = controller.setNameFormJson(nf);
        assertEquals("Credit Name", nf.getCreditName().getValue());
        assertEquals("Given Names", nf.getGivenNames().getValue());
        assertEquals("Family Name", nf.getFamilyName().getValue());

        Name name = new Name();
        name.setCreditName(new CreditName("Credit Name"));
        name.setFamilyName(new FamilyName("Family Name"));
        name.setGivenNames(new GivenNames("Given Names"));
        name.setVisibility(org.orcid.jaxb.model.v3.release.common.Visibility.PUBLIC);

        verify(mockRecordNameManager, times(1)).updateRecordName(eq(USER_ORCID), eq(name));
    }

    @Test
    public void testValidateBiography() {
        BiographyManager mockBiographyManager = Mockito.mock(BiographyManager.class);

        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        TargetProxyHelper.injectIntoProxy(controller, "biographyManager", mockBiographyManager);

        when(mockBiographyManager.exists(Mockito.anyString())).thenReturn(true);

        BiographyForm bf = new BiographyForm();
        bf.setVisibility(org.orcid.pojo.ajaxForm.Visibility.valueOf(Visibility.PUBLIC));
        // No NPE exception on empty bio
        controller.setBiographyFormJson(bf);
        assertNotNull(bf.getErrors());
        assertTrue(bf.getErrors().isEmpty());
        String bio = StringUtils.repeat('a', 5001);
        bf.setBiography(Text.valueOf(bio));
        controller.setBiographyFormJson(bf);
        assertEquals(1, bf.getErrors().size());
        assertEquals("Length.changePersonalInfoForm.biography", bf.getErrors().get(0));
        bio = StringUtils.repeat('a', 5000);
        bf.setBiography(Text.valueOf(bio));
        bf.setVisibility(null);
        controller.setBiographyFormJson(bf);
        assertEquals(1, bf.getErrors().size());
        assertEquals("common.visibility.not_blank", bf.getErrors().get(0));

        bf.setBiography(Text.valueOf(bio));
        bf.setVisibility(org.orcid.pojo.ajaxForm.Visibility.valueOf(Visibility.PUBLIC));
        controller.setBiographyFormJson(bf);
        assertTrue(bf.getErrors().isEmpty());

        Biography bioElement = new Biography();
        bioElement.setContent(bio);
        bioElement.setVisibility(org.orcid.jaxb.model.v3.release.common.Visibility.PUBLIC);

        verify(mockBiographyManager, times(1)).updateBiography(eq(USER_ORCID), eq(bioElement));
    }

    @Test
    public void testRevokeDelegate() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        ManageDelegate manageDelegate = new ManageDelegate();
        manageDelegate.setDelegateToManage("0000-0000-0000-0000");
        manageDelegate.setPassword("password");

        controller.revokeDelegate(manageDelegate);

        assertEquals(0, manageDelegate.getErrors().size());

        verify(mockGivenPermissionToManager, times(1)).remove(eq(USER_ORCID), eq("0000-0000-0000-0000"));
    }

    @Test
    public void validateEmailAddressTest() {
        assertTrue(controller.validateEmailAddress("test@orcid.org"));
        assertTrue(controller.validateEmailAddress("test.test@orcid.org"));
        assertTrue(controller.validateEmailAddress("test-test@orcid.org"));
        assertTrue(controller.validateEmailAddress("test_test@orcid.org"));
        assertTrue(controller.validateEmailAddress("1test@orcid.org"));
        assertTrue(controller.validateEmailAddress("test1@orcid.org"));
        // Examples from https://en.wikipedia.org/wiki/Email_address#Examples
        assertTrue(controller.validateEmailAddress("user.name+tag+sorting@example.com"));
        assertTrue(controller.validateEmailAddress("example-indeed@strange-example.com"));
        assertTrue(controller.validateEmailAddress("#!$%&'*+-/=?^_`{}|~@example.org"));

        assertFalse(controller.validateEmailAddress(null));
        assertFalse(controller.validateEmailAddress(""));
        assertFalse(controller.validateEmailAddress("@"));
        assertFalse(controller.validateEmailAddress("@."));
        assertFalse(controller.validateEmailAddress("test"));
        assertFalse(controller.validateEmailAddress("test@"));

        assertFalse(controller.validateEmailAddress("@test"));
        assertFalse(controller.validateEmailAddress("@test.com"));
        // Examples from https://en.wikipedia.org/wiki/Email_address#Examples
        assertFalse(controller.validateEmailAddress("Abc.example.com"));
        assertFalse(controller.validateEmailAddress("A@b@c@example.com"));
        assertFalse(controller.validateEmailAddress("john.doe@example..com"));

        assertFalse(controller.validateEmailAddress("test@test"));
        assertTrue(controller.validateEmailAddress("john..doe@example.com"));
        assertTrue(controller.validateEmailAddress("a\"b(c)d,e:f;g<h>i[j\\k]l@example.com"));

        assertTrue(controller.validateEmailAddress("test@test.inc"));
        assertTrue(controller.validateEmailAddress("test@test.africa"));
        assertTrue(controller.validateEmailAddress("test@test.中国"));
        assertTrue(controller.validateEmailAddress("test@test.llc"));
    }

    @Test
    public void testDeleteEmailJsonBlankEmail() {
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        Errors errors = controller.deleteEmailJson(mockRequest, "");
        assertNotNull(errors);
        assertEquals(1, errors.getErrors().size());
    }

    @Test
    public void testDeleteEmailJsonWrongOwner() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        when(mockEmailManager.findOrcidIdByEmail(eq("email@email.com"))).thenReturn("another-orcid-id");

        Errors errors = controller.deleteEmailJson(mockRequest, "email@email.com");
        assertNotNull(errors);
        assertEquals(1, errors.getErrors().size());

        verify(mockEmailManager, Mockito.times(1)).findOrcidIdByEmail(eq("email@email.com"));
    }

    @Test
    public void testDeleteEmailPrimaryEmail() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        when(mockEmailManager.findOrcidIdByEmail(eq("email@email.com"))).thenReturn(USER_ORCID);
        when(mockEmailManager.isPrimaryEmail(eq(USER_ORCID), eq("email@email.com"))).thenReturn(true);

        Errors errors = controller.deleteEmailJson(mockRequest, "email@email.com");
        assertNotNull(errors);
        assertEquals(1, errors.getErrors().size());

        verify(mockEmailManager, Mockito.times(1)).findOrcidIdByEmail(eq("email@email.com"));
        verify(mockEmailManager, Mockito.times(1)).isPrimaryEmail(eq(USER_ORCID), eq("email@email.com"));
    }

    @Test
    public void testDeleteEmailOnlyEmail() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        when(mockEmailManager.findOrcidIdByEmail(eq("email@email.com"))).thenReturn(USER_ORCID);
        when(mockEmailManager.isPrimaryEmail(eq(USER_ORCID), eq("email@email.com"))).thenReturn(false);
        when(mockEmailManager.isUsersOnlyEmail(eq(USER_ORCID), eq("email@email.com"))).thenReturn(true);

        Errors errors = controller.deleteEmailJson(mockRequest, "email@email.com");
        assertNotNull(errors);
        assertEquals(1, errors.getErrors().size());

        verify(mockEmailManager, Mockito.times(1)).findOrcidIdByEmail(eq("email@email.com"));
        verify(mockEmailManager, Mockito.times(1)).isPrimaryEmail(eq(USER_ORCID), eq("email@email.com"));
        verify(mockEmailManager, Mockito.times(1)).isUsersOnlyEmail(eq(USER_ORCID), eq("email@email.com"));
    }

    @Test
    public void testDeleteEmail() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        when(mockEmailManager.findOrcidIdByEmail(eq("email@email.com"))).thenReturn(USER_ORCID);
        when(mockEmailManager.isPrimaryEmail(eq(USER_ORCID), eq("email@email.com"))).thenReturn(false);
        when(mockEmailManager.isUsersOnlyEmail(eq(USER_ORCID), eq("email@email.com"))).thenReturn(false);
        when(mockEmailManager.removeEmail(eq(USER_ORCID), eq("email@email.com"))).thenReturn(true);

        Errors errors = controller.deleteEmailJson(mockRequest, "email@email.com");
        assertNotNull(errors);
        assertEquals(0, errors.getErrors().size());

        verify(mockEmailManager, Mockito.times(1)).findOrcidIdByEmail(eq("email@email.com"));
        verify(mockEmailManager, Mockito.times(1)).isPrimaryEmail(eq(USER_ORCID), eq("email@email.com"));
        verify(mockEmailManager, Mockito.times(1)).isUsersOnlyEmail(eq(USER_ORCID), eq("email@email.com"));
        verify(mockEmailManager, Mockito.times(1)).removeEmail(eq(USER_ORCID), eq("email@email.com"));
        verify(mockProfileHistoryEventManager, Mockito.times(1)).recordEmailUpdateEvent(eq(USER_ORCID), eq("127.0.0.1"), eq("Email email@email.com was removed from " + USER_ORCID));
    }

    @Test
    public void testVerifyEmail() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        Email email = new Email();
        email.setEmail("email@email.com");
        when(mockEmailManager.findPrimaryEmail(eq(USER_ORCID))).thenReturn(email);
        when(mockEmailManager.findOrcidIdByEmail(eq("email@email.com"))).thenReturn(USER_ORCID);

        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);
        controller.verifyEmail(mockRequest, "email@email.com");

        verify(mockRecordEmailSender, Mockito.times(1)).sendVerificationEmail(eq(USER_ORCID), eq("email@email.com"), eq(false));
    }

    @Test
    public void testValidateEmailRejectsNormalizedCurrentUserDuplicate() {
        String existing = USER_ORCID + "_1@test.orcid.org";
        when(mockEmailManager.emailExists(eq(existing))).thenReturn(true);
        when(mockProfileEntityManager.isProfileClaimedByEmail(eq(existing))).thenReturn(true);
        AddEmail email = new AddEmail();
        email.setValue("\u200b" + existing + "\u00a0");

        org.orcid.pojo.ajaxForm.Email result = controller.validatEmail(new MockHttpServletRequest(), email);

        assertEquals(existing, result.getValue());
        assertFalse(result.getErrors().isEmpty());
        verify(mockEmailManager).emailExists(eq(existing));
    }

    @Test
    public void testValidateEmailRejectsEmptyAfterFiltering() {
        for (String value : Arrays.asList("", "  ", "\u2003", "\u200b\ufeff")) {
            AddEmail email = new AddEmail();
            email.setValue(value);
            assertFalse(controller.validatEmail(new MockHttpServletRequest(), email).getErrors().isEmpty());
        }
        verify(mockEmailManager, Mockito.never()).emailExists(anyString());
    }

    @Test
    public void testValidateEmailChecksOtherOwnersAndAcceptsNewAddress() {
        String existing = "other@example.org";
        when(mockEmailManager.emailExists(eq(existing))).thenReturn(true);
        when(mockProfileEntityManager.isProfileClaimedByEmail(eq(existing))).thenReturn(true);
        AddEmail duplicate = new AddEmail();
        duplicate.setValue("other\u200b@example.org");
        assertFalse(controller.validatEmail(new MockHttpServletRequest(), duplicate).getErrors().isEmpty());

        AddEmail fresh = new AddEmail();
        fresh.setValue("new\u200b@example.org");
        assertTrue(controller.validatEmail(new MockHttpServletRequest(), fresh).getErrors().isEmpty());
        assertEquals("new@example.org", fresh.getValue());
    }

    @Test
    public void testAddEmailRejectsEmptyAfterFiltering() {
        when(mockOrcidSecurityManager.isPasswordConfirmationRequired()).thenReturn(false);
        AddEmail email = new AddEmail();
        email.setValue("\u200b\ufeff");
        assertFalse(controller.addEmails(new MockHttpServletRequest(), email).getErrors().isEmpty());
        verify(mockEmailManager, Mockito.never()).addEmail(anyString(), any());
        verify(mockRecordEmailSender, Mockito.never()).sendVerificationEmail(anyString(), anyString(), any());
    }

    @Test
    public void testAddEmailRejectsLocalPartLongerThan64() {
        when(mockOrcidSecurityManager.isPasswordConfirmationRequired()).thenReturn(false);
        AddEmail email = new AddEmail();
        email.setValue("a".repeat(65) + "@orcid.org");
        org.orcid.pojo.ajaxForm.Email result = controller.addEmails(new MockHttpServletRequest(), email);
        assertTrue(result.getErrors().contains("Email.personalInfoForm.email.localPartTooLong"));
        verify(mockEmailManager, Mockito.never()).addEmail(anyString(), any());

        AddEmail ok = new AddEmail();
        ok.setValue("a".repeat(64) + "@orcid.org");
        assertTrue(controller.validatEmail(new MockHttpServletRequest(), ok).getErrors().isEmpty());
    }

    @Test
    public void testValidateEmailRejectsDomainLongerThan255() {
        String domain = ("b".repeat(60) + ".").repeat(4) + "b".repeat(12) + ".org";
        assertEquals(260, domain.length());
        AddEmail email = new AddEmail();
        email.setValue("a@" + domain);
        assertTrue(controller.validatEmail(new MockHttpServletRequest(), email).getErrors().contains("Email.personalInfoForm.email.domainTooLong"));
    }

    @Test
    public void testEditEmailRejectsEmailLongerThan255() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        when(mockEmailManager.findOrcidIdByEmail(eq("old@orcid.org"))).thenReturn(USER_ORCID);
        String domain = ("b".repeat(60) + ".").repeat(3) + "b".repeat(60) + ".org";
        org.orcid.pojo.ajaxForm.EditEmail email = new org.orcid.pojo.ajaxForm.EditEmail();
        email.setEdited("a".repeat(10) + "@" + domain);
        email.setOriginal("old@orcid.org");

        org.orcid.pojo.ajaxForm.EditEmail result = controller.editEmail(new MockHttpServletRequest(), email);

        assertTrue(result.getErrors().contains("Email.personalInfoForm.email.tooLong"));
        verify(mockEmailManager, Mockito.never()).editEmail(anyString(), anyString(), anyString(), any());
    }

    @Test
    public void testSetEmailsDuplicateDoesNotDeleteExistingEmails() {
        String existing = USER_ORCID + "_1@test.orcid.org";
        when(mockOrcidSecurityManager.isPasswordConfirmationRequired()).thenReturn(false);
        when(mockEmailManager.emailExists(eq(existing))).thenReturn(true);
        when(mockProfileEntityManager.isProfileClaimedByEmail(eq(existing))).thenReturn(true);
        org.orcid.pojo.ajaxForm.Email email = new org.orcid.pojo.ajaxForm.Email();
        email.setValue("\u200b" + existing);
        email.setPrimary(true);
        org.orcid.pojo.ajaxForm.Emails emails = new org.orcid.pojo.ajaxForm.Emails();
        emails.setEmails(Arrays.asList(email));

        org.orcid.pojo.ajaxForm.Emails result = controller.setEmails(new MockHttpServletRequest(), emails);

        assertFalse(result.getErrors().isEmpty());
        verify(mockEmailManager, Mockito.never()).removeEmail(anyString(), anyString());
        verify(mockEmailManager, Mockito.never()).setPrimary(anyString(), anyString(), any());
        verify(mockRecordEmailSender, Mockito.never()).sendVerificationEmail(anyString(), anyString(), any());
    }

    @Test
    public void testAddEmail_noPrimaryEmailChange() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);

        AddEmail newEmail = new AddEmail();
        newEmail.setValue("new@email.com");
        newEmail.setPassword("password");
        newEmail.setCurrent(true);
        newEmail.setPrimary(false);
        newEmail.setVerified(false);

        when(mockEmailManager.addEmail(eq(USER_ORCID), eq(newEmail.toV3Email()))).thenReturn(Map.of());
        when(mockEmailManager.emailExists(eq("new@email.com"))).thenReturn(false);

        controller.addEmails(mockRequest, newEmail);

        verify(mockRecordEmailSender, Mockito.times(1)).sendVerificationEmail(eq(USER_ORCID), eq("new@email.com"), eq(false));
        verify(mockProfileHistoryEventManager, Mockito.times(1)).recordEmailUpdateEvent(eq(USER_ORCID), eq("127.0.0.1"), eq("Email new@email.com was added to " + USER_ORCID));
    }

    @Test
    public void testAddEmail_primaryEmailChange() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);

        AddEmail newEmail = new AddEmail();
        newEmail.setValue("new@email.com");
        newEmail.setPassword("password");
        newEmail.setCurrent(true);
        newEmail.setPrimary(false);
        newEmail.setVerified(false);

        when(mockEmailManager.addEmail(eq(USER_ORCID), eq(newEmail.toV3Email()))).thenReturn(Map.of("new", "new@email.com", "old", "old@email.com"));
        when(mockEmailManager.emailExists(eq("new@email.com"))).thenReturn(false);

        controller.addEmails(mockRequest, newEmail);

        verify(mockRecordEmailSender, Mockito.times(1)).sendVerificationEmail(eq(USER_ORCID), eq("new@email.com"), eq(false));
        verify(mockProfileHistoryEventManager, Mockito.times(1)).recordEmailUpdateEvent(eq(USER_ORCID), eq("127.0.0.1"), eq("Email new@email.com was added to " + USER_ORCID));
    }

    @Test
    public void testSetPrimary_nothingChange() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);

        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        when(mockEmailManager.findOrcidIdByEmail(eq("email@orcid.org"))).thenReturn(USER_ORCID);

        org.orcid.pojo.ajaxForm.Email email = new org.orcid.pojo.ajaxForm.Email();
        email.setValue("email@orcid.org");

        when(mockEmailManager.setPrimary(eq(USER_ORCID), eq("email@orcid.org"), eq(mockRequest))).thenReturn(Map.of());

        controller.setPrimary(mockRequest, email);

        verify(mockRecordEmailSender, Mockito.never()).sendVerificationEmail(any(), any(), any());
    }

    @Test
    public void testSetPrimary_primaryEmailChange() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);

        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        when(mockEmailManager.findOrcidIdByEmail(eq("email@orcid.org"))).thenReturn(USER_ORCID);

        org.orcid.pojo.ajaxForm.Email email = new org.orcid.pojo.ajaxForm.Email();
        email.setValue("email@orcid.org");

        when(mockEmailManager.setPrimary(eq(USER_ORCID), eq("email@orcid.org"), eq(mockRequest))).thenReturn(Map.of("new", "email@orcid.org", "old", "old@orcid.org"));

        controller.setPrimary(mockRequest, email);

        verify(mockRecordEmailSender, Mockito.never()).sendVerificationEmail(any(), any(), any());
    }

    @Test
    public void testSetPrimary_primaryEmailChangeAndPrimaryIsNotVerified() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);

        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        when(mockEmailManager.findOrcidIdByEmail(eq("email@orcid.org"))).thenReturn(USER_ORCID);

        org.orcid.pojo.ajaxForm.Email email = new org.orcid.pojo.ajaxForm.Email();
        email.setValue("email@orcid.org");
        email.setCurrent(true);
        email.setPrimary(false);
        email.setVerified(false);

        when(mockEmailManager.setPrimary(eq(USER_ORCID), eq("email@orcid.org"), eq(mockRequest))).thenReturn(Map.of("new", "email@orcid.org", "old", "old@orcid.org", "sendVerification", "true"));

        controller.setPrimary(mockRequest, email);

        verify(mockRecordEmailSender, Mockito.times(1)).sendVerificationEmail(eq(USER_ORCID), eq("email@orcid.org"), eq(true));
    }

    @Test
    public void testEditEmail_noPrimaryChange() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);

        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        when(mockEmailManager.findOrcidIdByEmail(eq("old@orcid.org"))).thenReturn(USER_ORCID);

        org.orcid.pojo.ajaxForm.EditEmail email = new org.orcid.pojo.ajaxForm.EditEmail();
        email.setEdited("email@orcid.org");
        email.setOriginal("old@orcid.org");

        when(mockEmailManager.editEmail(eq(USER_ORCID), eq("old@orcid.org"), eq("email@orcid.org"), any())).thenReturn(Map.of("verifyAddress", "email@orcid.org"));
        when(mockEmailManager.emailExists(eq("old@orcid.org"))).thenReturn(true);
        when(mockEmailManager.emailExists(eq("email@orcid.org"))).thenReturn(false);

        controller.editEmail(mockRequest, email);

        verify(mockRecordEmailSender, Mockito.times(1)).sendVerificationEmail(eq(USER_ORCID), eq("email@orcid.org"), eq(false));
    }

    @Test
    public void testEditEmail_primaryEmailChange() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);

        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        when(mockEmailManager.findOrcidIdByEmail(eq("old@orcid.org"))).thenReturn(USER_ORCID);

        org.orcid.pojo.ajaxForm.EditEmail email = new org.orcid.pojo.ajaxForm.EditEmail();
        email.setEdited("email@orcid.org");
        email.setOriginal("old@orcid.org");

        when(mockEmailManager.editEmail(eq(USER_ORCID), eq("old@orcid.org"), eq("email@orcid.org"), any())).thenReturn(Map.of("verifyAddress", "email@orcid.org", "new", "email@orcid.org", "old", "old@orcid.org"));
        controller.editEmail(mockRequest, email);

        verify(mockRecordEmailSender, Mockito.times(1)).sendVerificationEmail(eq(USER_ORCID), eq("email@orcid.org"), eq(true));
    }

    @Test
    public void testEmptyEmailSource() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        when(mockProfileEmailDomainManagerReadOnly.getEmailDomains(eq(USER_ORCID))).thenReturn(null);
        when(mockEmailManager.getPublicEmails(eq(USER_ORCID))).thenReturn(new Emails());
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);
        org.orcid.pojo.ajaxForm.Emails emails = controller.getEmails(mockRequest);

        assertEquals(3, emails.getEmails().size());

        org.orcid.pojo.ajaxForm.Email email1 = emails.getEmails().get(0);
        assertEquals(email1.getValue(), USER_ORCID + "_1@test.orcid.org");
        assertEquals(email1.getSource(), USER_ORCID);
        assertNull(email1.getSourceName());

        org.orcid.pojo.ajaxForm.Email email2 = emails.getEmails().get(1);
        assertEquals(email2.getValue(), USER_ORCID + "_2@test.orcid.org");
        assertNull(email2.getSource());
        assertEquals(email2.getSourceName(), USER_CREDIT_NAME);
    }

    @Test
    public void testEmailSourceWithSourceName() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        when(mockProfileEmailDomainManagerReadOnly.getEmailDomains(eq(USER_ORCID))).thenReturn(null);
        when(mockEmailManager.getPublicEmails(eq(USER_ORCID))).thenReturn(new Emails());
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);
        org.orcid.pojo.ajaxForm.Emails emails = controller.getEmails(mockRequest);

        assertEquals(3, emails.getEmails().size());

        org.orcid.pojo.ajaxForm.Email email2 = emails.getEmails().get(1);
        assertEquals(email2.getValue(), USER_ORCID + "_2@test.orcid.org");
        assertNull(email2.getSource());
        assertEquals(email2.getSourceName(), USER_CREDIT_NAME);
    }

    @Test
    public void testEmailSourceWithSourceId() {
        SecurityContextHolder.getContext().setAuthentication(getAuthentication(USER_ORCID));
        when(mockProfileEmailDomainManagerReadOnly.getEmailDomains(eq(USER_ORCID))).thenReturn(null);
        when(mockEmailManager.getPublicEmails(eq(USER_ORCID))).thenReturn(new Emails());
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        MockHttpSession mockSession = new MockHttpSession();
        mockRequest.setSession(mockSession);
        org.orcid.pojo.ajaxForm.Emails emails = controller.getEmails(mockRequest);

        assertEquals(3, emails.getEmails().size());

        org.orcid.pojo.ajaxForm.Email email3 = emails.getEmails().get(2);
        assertEquals(email3.getValue(), USER_ORCID + "_3@test.orcid.org");
        assertNull(email3.getSourceName());
        assertEquals(email3.getSource(), USER_ORCID);
    }



    protected Authentication getAuthentication(String orcid) {
        List<GrantedAuthority> roles = Arrays.asList(new SimpleGrantedAuthority(OrcidRoles.ROLE_USER.name()));
        UserDetails details = new User(orcid, "password", roles);
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(orcid, "password", roles);
        auth.setDetails(details);
        return auth;
    }

    private JWTClaimsSet createValidClaims(String orcid) throws java.text.ParseException {
        return new JWTClaimsSet.Builder()
                .subject(orcid)
                .expirationTime(new Date(System.currentTimeMillis() + 15 * 60 * 1000))
                .build();
    }

    @Test
    public void testVerifyDeactivationToken_ValidToken() throws java.text.ParseException {
        ExpiringLinkService.VerificationResult validResult = ExpiringLinkService.VerificationResult.valid(createValidClaims(USER_ORCID));
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(validResult);
        when(mockProfileEntityManager.isDeactivated(USER_ORCID)).thenReturn(false);
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        ExpiringLinkService.VerificationResult result = controller.verifyDeactivationToken(mockRequest, null, TEST_TOKEN);

        assertNotNull(result);
        assertEquals(ExpiringLinkService.VerificationStatus.VALID, result.getStatus());
        assertEquals(USER_ORCID, result.getClaims().getSubject());
    }

    @Test
    public void testVerifyDeactivationToken_ValidTokenButAlreadyDeactivated() throws java.text.ParseException {
        ExpiringLinkService.VerificationResult validResult = ExpiringLinkService.VerificationResult.valid(createValidClaims(USER_ORCID));
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(validResult);

        when(mockProfileEntityManager.isDeactivated(USER_ORCID)).thenReturn(true);
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        ExpiringLinkService.VerificationResult result = controller.verifyDeactivationToken(mockRequest, null, TEST_TOKEN);

        assertNotNull(result);
        assertEquals(ExpiringLinkService.VerificationStatus.INVALID, result.getStatus());
    }

    @Test
    public void testVerifyDeactivationToken_ExpiredToken() {
        ExpiringLinkService.VerificationResult expiredResult = ExpiringLinkService.VerificationResult.expired();
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(expiredResult);
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        ExpiringLinkService.VerificationResult result = controller.verifyDeactivationToken(mockRequest, null, TEST_TOKEN);

        assertNotNull(result);
        assertEquals(ExpiringLinkService.VerificationStatus.EXPIRED, result.getStatus());
    }

    @Test
    public void testVerifyDeactivationToken_InvalidToken() {
        ExpiringLinkService.VerificationResult invalidResult = ExpiringLinkService.VerificationResult.invalid();
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(invalidResult);
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        ExpiringLinkService.VerificationResult result = controller.verifyDeactivationToken(mockRequest, null, TEST_TOKEN);

        assertNotNull(result);
        assertEquals(ExpiringLinkService.VerificationStatus.INVALID, result.getStatus());
    }

    @Test
    public void testConfirmDeactivateOrcid_Success_No2FA() throws java.text.ParseException {
        ExpiringLinkService.VerificationResult validResult = ExpiringLinkService.VerificationResult.valid(createValidClaims(USER_ORCID));
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(validResult);
        when(twoFactorAuthenticationManager.userUsing2FA(USER_ORCID)).thenReturn(false);

        DeactivateOrcid deactivateForm = new DeactivateOrcid();
        deactivateForm.setPassword("good-password");
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        DeactivateOrcid response = controller.confirmDeactivateOrcid(mockRequest, null, TEST_TOKEN, deactivateForm);

        assertNotNull(response);
        assertTrue("Deactivation should be successful", response.isDeactivationSuccessful());
        assertEquals(ExpiringLinkService.VerificationStatus.VALID, response.getTokenVerification().getStatus());
        verify(mockEncryptionManager, times(1)).hashMatches(eq("good-password"), eq("password"));
        verify(mockProfileEntityManager, times(1)).deactivateRecord(USER_ORCID);
        verify(mockRecordEmailSender, Mockito.times(1)).sendOrcidDeactivatedEmail(eq(USER_ORCID));

    }

    @Test
    public void testConfirmDeactivateOrcid_Fail_InvalidToken() {
        ExpiringLinkService.VerificationResult invalidResult = ExpiringLinkService.VerificationResult.invalid();
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(invalidResult);

        DeactivateOrcid deactivateForm = new DeactivateOrcid();
        deactivateForm.setPassword("good-password");
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        DeactivateOrcid response = controller.confirmDeactivateOrcid(mockRequest, null, TEST_TOKEN, deactivateForm);

        assertNotNull(response);
        assertFalse("Deactivation should fail", response.isDeactivationSuccessful());
        assertEquals(ExpiringLinkService.VerificationStatus.INVALID, response.getTokenVerification().getStatus());
        verify(mockProfileEntityManager, times(0)).deactivateRecord(anyString());
        verify(mockRecordEmailSender, Mockito.times(0)).sendOrcidDeactivatedEmail(anyString());
    }

    @Test
    public void testConfirmDeactivateOrcid_Fail_InvalidPassword() throws java.text.ParseException {
        ExpiringLinkService.VerificationResult validResult = ExpiringLinkService.VerificationResult.valid(createValidClaims(USER_ORCID));
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(validResult);

        DeactivateOrcid deactivateForm = new DeactivateOrcid();
        deactivateForm.setPassword("invalid password");
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        DeactivateOrcid response = controller.confirmDeactivateOrcid(mockRequest, null, TEST_TOKEN, deactivateForm);

        assertNotNull(response);
        assertFalse("Deactivation should fail", response.isDeactivationSuccessful());
        assertTrue("Should be flagged as invalid password", response.isInvalidPassword());
        verify(mockEncryptionManager, times(1)).hashMatches(eq("invalid password"), eq("password"));
        verify(mockProfileEntityManager, times(0)).deactivateRecord(anyString());
        verify(mockRecordEmailSender, Mockito.times(0)).sendOrcidDeactivatedEmail(anyString());
    }

    @Test
    public void testConfirmDeactivateOrcid_Success_With2FACode() throws java.text.ParseException {
        ExpiringLinkService.VerificationResult validResult = ExpiringLinkService.VerificationResult.valid(createValidClaims(USER_ORCID));
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(validResult);
        when(twoFactorAuthenticationManager.userUsing2FA(USER_ORCID)).thenReturn(true);
        when(twoFactorAuthenticationManager.verificationCodeIsValid(eq("123456"), eq(USER_ORCID))).thenReturn(true);

        DeactivateOrcid deactivateForm = new DeactivateOrcid();
        deactivateForm.setPassword("good-password");
        deactivateForm.setTwoFactorCode("123456");
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        DeactivateOrcid response = controller.confirmDeactivateOrcid(mockRequest, null, TEST_TOKEN, deactivateForm);

        assertNotNull(response);
        assertTrue("Deactivation should be successful", response.isDeactivationSuccessful());
        assertTrue("2FA should be enabled", response.isTwoFactorEnabled());
        verify(mockEncryptionManager, times(1)).hashMatches(eq("good-password"), eq("password"));
        verify(mockProfileEntityManager, times(1)).deactivateRecord(USER_ORCID);
        verify(mockRecordEmailSender, Mockito.times(1)).sendOrcidDeactivatedEmail(eq(USER_ORCID));
    }

    @Test
    public void testConfirmDeactivateOrcid_Success_With2FARecoveryCode() throws java.text.ParseException {
        ExpiringLinkService.VerificationResult validResult = ExpiringLinkService.VerificationResult.valid(createValidClaims(USER_ORCID));
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(validResult);
        when(twoFactorAuthenticationManager.userUsing2FA(USER_ORCID)).thenReturn(true);
        when(mockBackupCodeManager.verify(eq(USER_ORCID), eq("recovery-code"))).thenReturn(true);

        DeactivateOrcid deactivateForm = new DeactivateOrcid();
        deactivateForm.setPassword("good-password");
        deactivateForm.setTwoFactorRecoveryCode("recovery-code");
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        DeactivateOrcid response = controller.confirmDeactivateOrcid(mockRequest, null, TEST_TOKEN, deactivateForm);

        assertNotNull(response);
        assertTrue("Deactivation should be successful", response.isDeactivationSuccessful());
        assertTrue("2FA should be enabled", response.isTwoFactorEnabled());
        verify(mockEncryptionManager, times(1)).hashMatches(eq("good-password"), eq("password"));
        verify(mockProfileEntityManager, times(1)).deactivateRecord(USER_ORCID);
        verify(mockRecordEmailSender, Mockito.times(1)).sendOrcidDeactivatedEmail(eq(USER_ORCID));
    }

    @Test
    public void testConfirmDeactivateOrcid_Fail_With2FA_NoCodeProvided() throws java.text.ParseException {
        ExpiringLinkService.VerificationResult validResult = ExpiringLinkService.VerificationResult.valid(createValidClaims(USER_ORCID));
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(validResult);
        when(twoFactorAuthenticationManager.userUsing2FA(USER_ORCID)).thenReturn(true);

        DeactivateOrcid deactivateForm = new DeactivateOrcid();
        deactivateForm.setPassword("good-password");
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        DeactivateOrcid response = controller.confirmDeactivateOrcid(mockRequest, null, TEST_TOKEN, deactivateForm);

        assertNotNull(response);
        assertFalse("Deactivation should fail", response.isDeactivationSuccessful());
        assertTrue("Should flag that 2FA is enabled", response.isTwoFactorEnabled());
        verify(mockEncryptionManager, times(1)).hashMatches(eq("good-password"), eq("password"));
        verify(mockProfileEntityManager, times(0)).deactivateRecord(anyString());
        verify(mockRecordEmailSender, Mockito.times(0)).sendOrcidDeactivatedEmail(anyString());
    }

    @Test
    public void testConfirmDeactivateOrcid_Fail_With2FA_InvalidCode() throws java.text.ParseException {
        ExpiringLinkService.VerificationResult validResult = ExpiringLinkService.VerificationResult.valid(createValidClaims(USER_ORCID));
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(validResult);
        when(twoFactorAuthenticationManager.userUsing2FA(USER_ORCID)).thenReturn(true);
        when(twoFactorAuthenticationManager.verificationCodeIsValid(eq("bad-code"), eq(USER_ORCID))).thenReturn(false);

        DeactivateOrcid deactivateForm = new DeactivateOrcid();
        deactivateForm.setPassword("good-password");
        deactivateForm.setTwoFactorCode("bad-code");
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        DeactivateOrcid response = controller.confirmDeactivateOrcid(mockRequest, null, TEST_TOKEN, deactivateForm);

        assertNotNull(response);
        assertFalse("Deactivation should fail", response.isDeactivationSuccessful());
        assertTrue("Should be flagged as invalid 2FA code", response.isInvalidTwoFactorCode());
        verify(mockEncryptionManager, times(1)).hashMatches(eq("good-password"), eq("password"));
        verify(mockProfileEntityManager, times(0)).deactivateRecord(anyString());
        verify(mockRecordEmailSender, Mockito.times(0)).sendOrcidDeactivatedEmail(anyString());
    }

    @Test
    public void testConfirmDeactivateOrcid_Fail_With2FA_InvalidRecoveryCode() throws java.text.ParseException {
        ExpiringLinkService.VerificationResult validResult = ExpiringLinkService.VerificationResult.valid(createValidClaims(USER_ORCID));
        when(mockExpiringLinkService.verifyToken(TEST_TOKEN)).thenReturn(validResult);
        when(twoFactorAuthenticationManager.userUsing2FA(USER_ORCID)).thenReturn(true);
        when(mockBackupCodeManager.verify(eq(USER_ORCID), eq("bad-recovery-code"))).thenReturn(false);

        DeactivateOrcid deactivateForm = new DeactivateOrcid();
        deactivateForm.setPassword("good-password");
        deactivateForm.setTwoFactorRecoveryCode("bad-recovery-code");
        MockHttpServletRequest mockRequest = new MockHttpServletRequest();
        DeactivateOrcid response = controller.confirmDeactivateOrcid(mockRequest, null, TEST_TOKEN, deactivateForm);

        assertNotNull(response);
        assertFalse("Deactivation should fail", response.isDeactivationSuccessful());
        assertTrue("Should be flagged as invalid recovery code", response.isInvalidTwoFactorRecoveryCode());
        verify(mockEncryptionManager, times(1)).hashMatches(eq("good-password"), eq("password"));
        verify(mockProfileEntityManager, times(0)).deactivateRecord(anyString());
        verify(mockRecordEmailSender, Mockito.times(0)).sendOrcidDeactivatedEmail(anyString());
    }

    @Test
    public void invalidEmailDelegateSearchIsRejectedBeforeLookup() {
        DelegateInvitationSearchRequest request = new DelegateInvitationSearchRequest();
        request.setLookupType("EMAIL");
        request.setValue("dan@jhgjh");

        DelegateInvitationSearchResult result = controller.searchDelegateInvitation(request);

        assertEquals("INVALID", result.getStatus());
        verify(mockEmailManager, times(0)).find(anyString());
        verify(mockDelegateInvitationManager, times(0)).checkEligibility(anyString(), anyString());
    }

    @Test
    public void invalidOrcidDelegateSearchIsRejectedBeforeLookup() {
        DelegateInvitationSearchRequest request = new DelegateInvitationSearchRequest();
        request.setLookupType("ORCID");
        request.setValue("1234-5678-9");

        DelegateInvitationSearchResult result = controller.searchDelegateInvitation(request);

        assertEquals("INVALID", result.getStatus());
        verify(mockProfileEntityManagerReadOnly, times(0)).isOrcidValidAsDelegate(anyString());
        verify(mockDelegateInvitationManager, times(0)).checkEligibility(anyString(), anyString());
    }

    @Test
    public void wellFormedUnknownOrcidWithInvalidChecksumReturnsNotFound() {
        String orcid = "0101-0101-0101-0101";
        DelegateInvitationSearchRequest request = new DelegateInvitationSearchRequest();
        request.setLookupType("ORCID");
        request.setValue(orcid);
        when(mockProfileEntityManagerReadOnly.isOrcidValidAsDelegate(orcid)).thenReturn(false);

        assertEquals("NOT_FOUND", controller.searchDelegateInvitation(request).getStatus());
        verify(mockProfileEntityManagerReadOnly).isOrcidValidAsDelegate(orcid);
        verify(mockDelegateInvitationManager, times(0)).checkEligibility(anyString(), anyString());
    }

    @Test
    public void delegateInvitationNoticesUseInvitationIds() {
        DelegateInvitationEntity invitation = new DelegateInvitationEntity();
        invitation.setId(42L);
        invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
        invitation.setEnteredEmail("delegate@example.org");
        when(mockDelegateInvitationManager.getUnacknowledgedNotices(USER_ORCID)).thenReturn(Arrays.asList(invitation));

        List<DelegateInvitationNotice> notices = controller.getDelegateInvitationNotices();

        assertEquals(1, notices.size());
        assertEquals(Long.valueOf(42L), notices.get(0).getInvitationId());
        assertEquals("EMAIL", notices.get(0).getLookupType());
        assertEquals("delegate@example.org", notices.get(0).getEnteredEmail());
    }

    @Test
    public void declinedOrcidNoticeContainsPublicRecipientDetails() {
        String orcid = "0000-0002-1825-0097";
        DelegateInvitationEntity invitation = new DelegateInvitationEntity();
        invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
        invitation.setRecipientOrcid(orcid);
        when(mockDelegateInvitationManager.getUnacknowledgedNotices(USER_ORCID)).thenReturn(Arrays.asList(invitation));
        when(mockRecordNameManagerReadOnlyV3.fetchDisplayablePublicName(orcid)).thenReturn("Public Person");

        DelegateInvitationNotice notice = controller.getDelegateInvitationNotices().get(0);

        assertEquals(orcid, notice.getRecipientOrcid());
        assertEquals("Public Person", notice.getRecipientName());
    }

    @Test
    public void expiredOrcidNoticeContainsPublicRecipientDetails() {
        String orcid = "0000-0002-1825-0097";
        DelegateInvitationEntity invitation = new DelegateInvitationEntity();
        invitation.setStatus(DelegateInvitationEntity.Status.EXPIRED);
        invitation.setRecipientOrcid(orcid);
        when(mockDelegateInvitationManager.getUnacknowledgedNotices(USER_ORCID)).thenReturn(Arrays.asList(invitation));
        when(mockRecordNameManagerReadOnlyV3.fetchDisplayablePublicName(orcid)).thenReturn("Public Person");

        DelegateInvitationNotice notice = controller.getDelegateInvitationNotices().get(0);

        assertEquals(orcid, notice.getRecipientOrcid());
        assertEquals("Public Person", notice.getRecipientName());
    }

    @Test
    public void declinedEmailNoticeDoesNotExposeRecipientIdentity() {
        DelegateInvitationEntity invitation = new DelegateInvitationEntity();
        invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
        invitation.setRecipientOrcid("0000-0002-1825-0097");
        invitation.setEnteredEmail("delegate@example.org");
        when(mockDelegateInvitationManager.getUnacknowledgedNotices(USER_ORCID)).thenReturn(Arrays.asList(invitation));

        DelegateInvitationNotice notice = controller.getDelegateInvitationNotices().get(0);

        assertEquals("delegate@example.org", notice.getEnteredEmail());
        assertNull(notice.getRecipientOrcid());
        assertNull(notice.getRecipientName());
    }

    @Test
    public void acknowledgeDelegateInvitationNoticePassesInvitationId() {
        DelegateInvitationActionRequest request = new DelegateInvitationActionRequest();
        request.setInvitationId(42L);
        when(mockDelegateInvitationManager.acknowledgeNotice(USER_ORCID, 42L)).thenReturn(true);

        DelegateInvitationActionResult result = controller.acknowledgeDelegateInvitationNotice(request);

        assertEquals("ACKNOWLEDGED", result.getStatus());
        verify(mockDelegateInvitationManager).acknowledgeNotice(USER_ORCID, 42L);
    }

    @Test
    public void emailDelegateSearchDoesNotExposeResolvedOrcid() {
        String recipientOrcid = "0000-0000-0000-0005";
        EmailEntity emailEntity = new EmailEntity();
        emailEntity.setOrcid(recipientOrcid);
        when(mockEmailManager.find(eq("delegate@example.org"))).thenReturn(emailEntity);
        when(mockProfileEntityManagerReadOnly.isOrcidValidAsDelegate(eq(recipientOrcid))).thenReturn(true);
        when(mockDelegateInvitationManager.checkEligibility(eq(USER_ORCID), eq(recipientOrcid))).thenReturn(DelegateInvitationManager.Eligibility.AVAILABLE);

        DelegateInvitationSearchRequest request = new DelegateInvitationSearchRequest();
        request.setLookupType("EMAIL");
        request.setValue("delegate@example.org");
        DelegateInvitationSearchResult result = controller.searchDelegateInvitation(request);

        assertEquals("FOUND", result.getStatus());
        assertEquals("delegate@example.org", result.getEmailAddress());
        assertNull(result.getOrcid());
        assertNull(result.getPublicName());
        assertNull(result.getPublicRecordUrl());
        verify(mockDelegateInvitationManager, times(0)).createInvitation(anyString(), anyString(), any(), any());
    }

    @Test
    public void orcidDelegateSearchReturnsPublicRecordDetails() {
        String recipientOrcid = "0000-0002-1825-0097";
        when(mockOrcidUrlManager.getBaseUrl()).thenReturn("https://dev.orcid.org/");
        when(mockOrcidUrlManager.getPubBaseUrl()).thenReturn("https://pub.dev.orcid.org/v3.0");
        when(mockProfileEntityManagerReadOnly.isOrcidValidAsDelegate(eq(recipientOrcid))).thenReturn(true);
        when(mockDelegateInvitationManager.checkEligibility(eq(USER_ORCID), eq(recipientOrcid))).thenReturn(DelegateInvitationManager.Eligibility.AVAILABLE);
        when(mockRecordNameManagerReadOnlyV3.fetchDisplayablePublicName(eq(recipientOrcid))).thenReturn("Public Person");

        DelegateInvitationSearchRequest request = new DelegateInvitationSearchRequest();
        request.setLookupType("ORCID");
        request.setValue(recipientOrcid);
        DelegateInvitationSearchResult result = controller.searchDelegateInvitation(request);

        assertEquals("FOUND", result.getStatus());
        assertEquals(recipientOrcid, result.getOrcid());
        assertEquals("Public Person", result.getPublicName());
        assertEquals("https://dev.orcid.org/" + recipientOrcid, result.getPublicRecordUrl());
    }

    @Test
    public void sendDelegateInvitationCreatesPendingInvitationOnlyAfterRevalidation() {
        String recipientOrcid = "0000-0000-0000-0005";
        EmailEntity emailEntity = new EmailEntity();
        emailEntity.setOrcid(recipientOrcid);
        when(mockEmailManager.find(eq("delegate@example.org"))).thenReturn(emailEntity);
        when(mockProfileEntityManagerReadOnly.isOrcidValidAsDelegate(eq(recipientOrcid))).thenReturn(true);
        when(mockDelegateInvitationManager.checkEligibility(eq(USER_ORCID), eq(recipientOrcid))).thenReturn(DelegateInvitationManager.Eligibility.AVAILABLE);
        when(mockDelegateInvitationManager.createInvitation(eq(USER_ORCID), eq(recipientOrcid), eq(DelegateInvitationEntity.LookupType.EMAIL),
                eq("delegate@example.org"))).thenReturn(new DelegateInvitationManager.CreationResult(DelegateInvitationManager.CreationStatus.CREATED, null));

        DelegateInvitationSearchRequest request = new DelegateInvitationSearchRequest();
        request.setLookupType("EMAIL");
        request.setValue("delegate@example.org");
        DelegateInvitationActionResult result = controller.sendDelegateInvitation(request);

        assertEquals("SENT", result.getStatus());
        verify(mockDelegateInvitationManager).createInvitation(eq(USER_ORCID), eq(recipientOrcid), eq(DelegateInvitationEntity.LookupType.EMAIL),
                eq("delegate@example.org"));
        verify(mockGivenPermissionToManager, times(0)).create(anyString(), anyString());
    }

    @Test
    public void testRevokeOwnDelegate() {
        ManageDelegate manageDelegate = new ManageDelegate();
        manageDelegate.setDelegateToManage("0000-0000-0000-0005");
        
        controller.revokeOwnDelegate(manageDelegate);
        verify(mockGivenPermissionToManager, times(1)).remove(eq("0000-0000-0000-0005"), eq(USER_ORCID));
        verify(mockNotificationManager, times(1)).sendRevokeNotificationToUserGrantingPermission(eq("0000-0000-0000-0005"), eq(USER_ORCID));
    }

    @Test
    public void testGetDefaultPreference() {
        ProfileEntity entity = new ProfileEntity();
        entity.setActivitiesVisibilityDefault(Visibility.PRIVATE.value());
        when(mockProfileEntityCacheManager.retrieve(eq(USER_ORCID))).thenReturn(entity);

        Map<String, Object> result = controller.getDefaultPreference(new MockHttpServletRequest());
        assertEquals(Visibility.PRIVATE.value(), result.get("default_visibility"));
    }

    @Test
    public void testSetDefaultVisibility() {
        controller.setDefaultVisibility("LIMITED");
        verify(mockPreferenceManager, times(1)).updateDefaultVisibility(eq(USER_ORCID), eq(Visibility.LIMITED));
    }

    @Test
    public void testGetProfileCountryJson() {
        Addresses addresses = new Addresses();
        when(mockAddressManagerReadOnly.getAddresses(eq(USER_ORCID))).thenReturn(addresses);

        AddressesForm result = controller.getProfileCountryJson(new MockHttpServletRequest());
        assertNotNull(result);
    }

    @Test
    public void testGetNameForm() {
        Name name = new Name();
        name.setGivenNames(new GivenNames("Given"));
        when(mockRecordNameManager.getRecordName(eq(USER_ORCID))).thenReturn(name);

        NamesForm form = controller.getNameForm();
        assertEquals("Given", form.getGivenNames().getValue());
    }

    @Test
    public void testGetBiographyForm() {
        Biography bio = new Biography();
        bio.setContent("Bio content");
        when(mockBiographyManager.getBiography(eq(USER_ORCID))).thenReturn(bio);

        BiographyForm form = controller.getBiographyForm();
        assertEquals("Bio content", form.getBiography().getValue());
    }

    @Test
    public void testRevokeApplication() {
        controller.revokeApplication("client-id");
        verify(mockTrustedPartiesService, times(1)).disableClientAccess(eq("client-id"), eq(USER_ORCID));
    }

    @Test
    public void testRevokeSocialAccount_Success() {
        ManageSocialAccount manageSocialAccount = new ManageSocialAccount();
        manageSocialAccount.setPassword("good-password");
        UserconnectionPK id = new UserconnectionPK();
        id.setProviderid("google");
        id.setProvideruserid("12345");
        manageSocialAccount.setId(id);

        ProfileEntity profile = new ProfileEntity();
        profile.setEncryptedPassword("encrypted-password");
        when(mockProfileEntityCacheManager.retrieve(eq(USER_ORCID))).thenReturn(profile);
        when(mockEncryptionManager.hashMatches(eq("good-password"), eq("encrypted-password"))).thenReturn(true);
        when(twoFactorAuthenticationManager.validateTwoFactorAuthForm(eq(USER_ORCID), any())).thenReturn(true);
        
        UserconnectionEntity entity = new UserconnectionEntity();
        entity.setId(id);
        when(mockUserConnectionManager.findByProviderIdAndProviderUserId(eq("12345"), eq("google"))).thenReturn(entity);

        ManageSocialAccount result = controller.revokeSocialAccount(manageSocialAccount);
        assertTrue(result.isSuccess());
        verify(mockUserConnectionManager, times(1)).remove(eq(USER_ORCID), eq(id));
    }

    @Test
    public void testRevokeSocialAccount_InvalidPassword() {
        ManageSocialAccount manageSocialAccount = new ManageSocialAccount();
        manageSocialAccount.setPassword("bad-password");
        
        ProfileEntity profile = new ProfileEntity();
        profile.setEncryptedPassword("encrypted-password");
        when(mockProfileEntityCacheManager.retrieve(eq(USER_ORCID))).thenReturn(profile);
        when(mockEncryptionManager.hashMatches(eq("bad-password"), eq("encrypted-password"))).thenReturn(false);

        ManageSocialAccount result = controller.revokeSocialAccount(manageSocialAccount);
        assertTrue(result.isInvalidPassword());
        assertFalse(result.isSuccess());
    }

    @Test
    public void testChangedPasswordJson_Success() {
        ChangePassword cp = new ChangePassword();
        cp.setOldPassword("old-password");
        cp.setPassword("NewPassword123!");
        cp.setRetypedPassword("NewPassword123!");

        ProfileEntity profile = new ProfileEntity();
        profile.setEncryptedPassword("encrypted-old-password");
        when(mockProfileEntityCacheManager.retrieve(eq(USER_ORCID))).thenReturn(profile);
        when(mockEncryptionManager.hashMatches(eq("old-password"), eq("encrypted-old-password"))).thenReturn(true);
        when(twoFactorAuthenticationManager.validateTwoFactorAuthForm(eq(USER_ORCID), any())).thenReturn(true);
        when(mockEmailManager.getEmails(eq(USER_ORCID))).thenReturn(new Emails());

        ChangePassword result = controller.changedPasswordJson(new MockHttpServletRequest(), cp);
        assertTrue(result.isSuccess());
        verify(mockProfileEntityManager, times(1)).updatePassword(eq(USER_ORCID), eq("NewPassword123!"));
        verify(mockSessionRepository).evictSessionsKeepCurrent(USER_ORCID, null);
    }

    @Test
    public void testGetEmailFrequencyOptions() {
        when(mockEmailManager.getEmailFrequencyOptions()).thenReturn(new EmailFrequencyOptions());
        EmailFrequencyOptions options = controller.getEmailFrequencyOptions();
        assertNotNull(options);
    }

    @Test
    public void testInterstitialFlags() {
        when(mockProfileInterstitialFlagManagerReadOnly.hasInterstitialFlag(eq(USER_ORCID), eq("test-flag"))).thenReturn(true);
        assertTrue(controller.hasInterstitialFlag("test-flag"));

        ProfileInterstitialFlagEntity entity = new ProfileInterstitialFlagEntity();
        when(mockProfileInterstitialFlagManager.addInterstitialFlag(eq(USER_ORCID), eq("test-flag"))).thenReturn(entity);
        assertEquals(entity, controller.addInterstitialFlag("test-flag"));

        when(mockProfileInterstitialFlagManagerReadOnly.findByOrcid(eq(USER_ORCID))).thenReturn(Arrays.asList("flag1", "flag2"));
        List<String> flags = controller.getInterstitialFlags();
        assertEquals(2, flags.size());
        assertTrue(flags.contains("flag1"));
        assertTrue(flags.contains("flag2"));
    }

    @Test
    public void testGetTrustedOrgs() {
        List<ApplicationSummary> apps = new ArrayList<>();
        when(mockProfileEntityManager.getApplications(eq(USER_ORCID))).thenReturn(apps);
        List<ApplicationSummary> result = controller.getTrustedOrgs();
        assertEquals(apps, result);
    }

    @Test
    public void testAuthorizeDelegatesRequest_Success() throws Exception {
        String key = Base64.encodeBase64String("{\"managed\":\"0000-0000-0000-0001\",\"trusted\":\"0000-0000-0000-0005\"}".getBytes("UTF-8"));
        when(mockEncryptionManager.decryptForExternalUse(anyString())).thenReturn("{\"managed\":\"0000-0000-0000-0001\",\"trusted\":\"0000-0000-0000-0005\"}");
        when(mockEmailManager.isPrimaryEmailVerified(eq(USER_ORCID))).thenReturn(true);
        when(mockOrcidUrlManager.getBaseUrl()).thenReturn("https://orcid.org");
        
        ModelAndView mav = controller.authorizeDelegatesRequest(key);
        assertEquals("redirect:https://orcid.org/account?delegate=0000-0000-0000-0005", mav.getViewName());
        verify(mockGivenPermissionToManager, times(1)).create(eq(USER_ORCID), eq("0000-0000-0000-0005"));
    }
}