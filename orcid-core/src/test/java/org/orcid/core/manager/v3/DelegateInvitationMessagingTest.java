package org.orcid.core.manager.v3;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.orcid.core.manager.ProfileEntityCacheManager;
import org.orcid.core.manager.impl.OrcidUrlManager;
import org.orcid.core.manager.impl.TemplateManagerImpl;
import org.orcid.core.manager.v3.impl.DelegateInvitationMessaging;
import org.orcid.persistence.dao.NotificationDao;
import org.orcid.persistence.jpa.entities.DelegateInvitationEntity;
import org.orcid.persistence.jpa.entities.NotificationDelegateEntity;
import org.orcid.persistence.jpa.entities.NotificationEntity;
import org.orcid.persistence.jpa.entities.ProfileEntity;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

@RunWith(MockitoJUnitRunner.class)
public class DelegateInvitationMessagingTest {
    private static final String SENDER = "0000-0000-0000-0006";
    private static final String RECIPIENT = "0000-0000-0000-0003";
    private static final String TOKEN = "7e7d2ab1-0cf9-4c65-99ed-1809af5d5e75";

    @Mock
    private NotificationDao notificationDao;
    @Mock
    private ProfileEntityCacheManager profileEntityCacheManager;
    @Mock
    private OrcidUrlManager orcidUrlManager;
    @Mock
    private org.orcid.core.manager.v3.read_only.RecordNameManagerReadOnly recordNameManagerReadOnly;
    @InjectMocks
    private DelegateInvitationMessaging messaging;

    private final List<NotificationDelegateEntity> saved = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        TemplateManagerImpl templates = new TemplateManagerImpl();
        templates.afterPropertiesSet();
        ReloadableResourceBundleMessageSource messages = new ReloadableResourceBundleMessageSource();
        messages.setBasename("classpath:i18n/notification_delegate_invitation");
        messages.setDefaultEncoding("UTF-8");
        messages.setFallbackToSystemLocale(false);
        messages.setDefaultLocale(java.util.Locale.ENGLISH);
        ReflectionTestUtils.setField(messaging, "templateManager", templates);
        ReflectionTestUtils.setField(messaging, "messages", messages);
        lenient().when(orcidUrlManager.getBaseUrl()).thenReturn("https://orcid.org/");
        doAnswer(call -> {
            NotificationDelegateEntity entity = call.getArgument(0);
            entity.setId((long) saved.size() + 1);
            saved.add(entity);
            return null;
        }).when(notificationDao).persist(any(NotificationEntity.class));
    }

    @Test
    public void invitationTranslationsContainNoParametersOrHtml() throws Exception {
        Properties properties = new Properties();
        try (java.io.InputStream input = getClass().getResourceAsStream("/i18n/notification_delegate_invitation_en.properties")) {
            assertNotNull(input);
            properties.load(new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
        }
        assertFalse(properties.isEmpty());
        properties.forEach((key, value) -> {
            String text = (String) value;
            assertFalse(key + " contains a parameter", text.matches("(?s).*\\{\\d+[^}]*}.*"));
            assertFalse(key + " contains HTML", text.matches("(?s).*<[^>]+>.*"));
        });
    }

    @Test
    public void invitationBundlesHaveMatchingKeysAndEnglishFallback() throws Exception {
        Properties english = new Properties();
        try (java.io.InputStream input = getClass().getResourceAsStream("/i18n/notification_delegate_invitation_en.properties")) {
            assertNotNull(input);
            english.load(new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
        }
        ReloadableResourceBundleMessageSource messages = new ReloadableResourceBundleMessageSource();
        messages.setBasename("classpath:i18n/notification_delegate_invitation");
        messages.setDefaultEncoding("UTF-8");
        messages.setFallbackToSystemLocale(false);
        messages.setDefaultLocale(java.util.Locale.ENGLISH);
        for (String language : new String[] { "xx", "lr", "rl" }) {
            Properties localized = new Properties();
            try (java.io.InputStream input = getClass().getResourceAsStream("/i18n/notification_delegate_invitation_" + language + ".properties")) {
                assertNotNull(input);
                localized.load(new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8));
            }
            assertEquals(english.stringPropertyNames(), localized.stringPropertyNames());
            for (String key : english.stringPropertyNames()) {
                assertEquals(language.toUpperCase(java.util.Locale.ROOT), messages.getMessage(key, null, new java.util.Locale(language)));
                assertEquals(english.getProperty(key), messages.getMessage(key, null, java.util.Locale.FRENCH));
            }
        }
    }

    @Test
    public void senderInvitationAndAcceptanceUseSavedAccountLanguage() {
        ProfileEntity profile = new ProfileEntity();
        profile.setLocale("XX");
        when(profileEntityCacheManager.retrieve(SENDER)).thenReturn(profile);
        when(recordNameManagerReadOnly.fetchDisplayablePublicName(RECIPIENT)).thenReturn("Public Name");
        DelegateInvitationEntity invitation = invitation(null);
        messaging.created(invitation, TOKEN);
        invitation.setStatus(DelegateInvitationEntity.Status.ACCEPTED);
        messaging.responded(invitation);

        for (NotificationDelegateEntity notification : new NotificationDelegateEntity[] { saved.get(0), saved.get(2) }) {
            assertEquals("xx", notification.getLang());
            assertTrue(notification.getSubject().contains("XX"));
            assertTrue(notification.getSubject().contains("Public Name"));
            assertTrue(notification.getBodyText().contains("XX"));
            assertTrue(notification.getBodyHtml().contains("https://orcid.org/" + RECIPIENT));
            assertFalse(notification.getBodyText().contains("account delegate"));
            assertFalse(notification.getBodyHtml().contains("account delegate"));
        }
    }

    @Test
    public void senderAndRecipientMessagesUseTheirOwnProfileLanguages() {
        ProfileEntity sender = new ProfileEntity();
        ProfileEntity recipient = new ProfileEntity();
        when(profileEntityCacheManager.retrieve(SENDER)).thenReturn(sender);
        when(profileEntityCacheManager.retrieve(RECIPIENT)).thenReturn(recipient);

        for (boolean senderIsEnglish : new boolean[] { true, false }) {
            sender.setLocale(senderIsEnglish ? "EN" : "XX");
            recipient.setLocale(senderIsEnglish ? "XX" : "EN");
            for (String email : new String[] { null, "other@example.org" }) {
                saved.clear();
                DelegateInvitationEntity invitation = invitation(email);
                messaging.created(invitation, TOKEN);
                invitation.setStatus(DelegateInvitationEntity.Status.ACCEPTED);
                messaging.responded(invitation);
                invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
                messaging.responded(invitation);

                assertEquals(6, saved.size());
                for (int i = 0; i < saved.size(); i++) {
                    NotificationDelegateEntity notification = saved.get(i);
                    boolean english = i % 2 == 0 ? senderIsEnglish : !senderIsEnglish;
                    assertEquals(i % 2 == 0 ? SENDER : RECIPIENT, notification.getOrcid());
                    assertEquals(english ? "en" : "xx", notification.getLang());
                    assertEquals(!english, notification.getSubject().contains("XX"));
                    assertEquals(!english, notification.getBodyText().contains("XX"));
                    assertEquals(!english, notification.getBodyHtml().contains("XX"));
                }
            }
        }
    }

    @Test
    public void revokeBundlesContainPseudoLocaleKeysWithoutParameters() throws Exception {
        Properties english = new Properties();
        try (java.io.InputStream input = getClass().getResourceAsStream("/i18n/notification_delegate_en.properties")) {
            assertNotNull(input);
            english.load(input);
        }
        for (String language : new String[] { "xx", "lr", "rl" }) {
            Properties localized = new Properties();
            try (java.io.InputStream input = getClass().getResourceAsStream("/i18n/notification_delegate_" + language + ".properties")) {
                assertNotNull(input);
                localized.load(input);
            }
            assertTrue(localized.stringPropertyNames().containsAll(english.stringPropertyNames()));
            for (String key : english.stringPropertyNames()) {
                assertEquals(language.toUpperCase(java.util.Locale.ROOT), localized.getProperty(key));
            }
            Properties subjects = new Properties();
            try (java.io.InputStream input = getClass().getResourceAsStream("/i18n/email_subject_" + language + ".properties")) {
                assertNotNull(input);
                subjects.load(input);
            }
            assertEquals("xx".equals(language) ? "X" : language.toUpperCase(java.util.Locale.ROOT), subjects.getProperty("email.subject.delegate.revoked"));
        }
    }

    @Test
    public void invitationLinksOpenInNewTabs() {
        for (String email : new String[] { null, "other@example.org" }) {
            DelegateInvitationEntity invitation = invitation(email);
            messaging.created(invitation, TOKEN);
            invitation.setStatus(DelegateInvitationEntity.Status.ACCEPTED);
            messaging.responded(invitation);
            invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
            messaging.responded(invitation);
        }
        int links = 0;
        for (NotificationDelegateEntity notification : saved) {
            java.util.regex.Matcher anchors = java.util.regex.Pattern.compile("<a\\s+[^>]*>").matcher(notification.getBodyHtml());
            while (anchors.find()) {
                links++;
                assertTrue(anchors.group().contains("target=\"_blank\""));
                assertTrue(anchors.group().contains("rel=\"noopener noreferrer\""));
            }
        }
        assertTrue(links >= 12);
    }

    @Test
    public void creationRendersActionLinksAndKeepsEmailAddressesPrivate() {
        DelegateInvitationEntity invitation = invitation("other@example.org");
        ProfileEntity profile = new ProfileEntity();
        profile.setLocale("FR");
        when(profileEntityCacheManager.retrieve(RECIPIENT)).thenReturn(profile);
        messaging.created(invitation, TOKEN);

        assertEquals(2, saved.size());
        NotificationDelegateEntity sender = saved.get(0);
        NotificationDelegateEntity recipient = saved.get(1);
        assertEquals(Long.valueOf(2), invitation.getActionableNotificationId());
        assertEquals(SENDER, sender.getOrcid());
        assertEquals(RECIPIENT, recipient.getOrcid());
        assertTrue(sender.isSendable());
        assertTrue(recipient.isSendable());
        assertEquals("fr", recipient.getLang());
        assertTrue(recipient.getBodyText().contains("https://orcid.org/delegate-invitation?token=" + TOKEN + "&decision=ACCEPT"));
        assertTrue(recipient.getBodyHtml().contains("&amp;decision=DECLINE"));
        assertTrue(sender.getBodyText().contains("other@example.org"));
        assertFalse(sender.getBodyText().contains(RECIPIENT));
        assertFalse(recipient.getBodyText().contains("@"));
        assertFalse(recipient.getBodyHtml().contains("@"));
        assertFalse(sender.getBodyText().contains(TOKEN));
        assertTrue(recipient.getBodyText().contains(SENDER));
        assertTrue(recipient.getBodyText().contains("Name is private"));
        assertTrue(recipient.getBodyHtml().contains("<strong>Name is private</strong>"));
    }


    @Test
    public void recipientInvitationShowsPublicNameAndStyledActionsSafely() {
        when(recordNameManagerReadOnly.fetchDisplayablePublicName(SENDER)).thenReturn("Alice <Example>");
        messaging.created(invitation("other@example.org"), TOKEN);

        NotificationDelegateEntity recipient = saved.get(1);
        assertEquals("Alice <Example> has invited you to be an account delegate", recipient.getSubject());
        String html = recipient.getBodyHtml();
        assertTrue(html.contains("<strong>Alice &lt;Example&gt;</strong>"));
        assertTrue(html.contains("href=\"https://orcid.org/" + SENDER + "\""));
        assertTrue(html.contains("Accept the invitation"));
        assertTrue(html.contains("Decline the invitation"));
        assertTrue(html.contains("href=\"https://orcid.org/delegate-invitation?token=" + TOKEN + "&amp;decision=ACCEPT\" style=\"display:inline-block;background:#285c75;color:#fff;padding:12px 16px;border-radius:4px;text-decoration:none;\">Accept delegate invitation</a>"));
        assertTrue(html.contains("href=\"https://orcid.org/delegate-invitation?token=" + TOKEN + "&amp;decision=DECLINE\" style=\"display:inline-block;background:#c43c39;color:#fff;padding:12px 16px;border-radius:4px;text-decoration:none;\">Decline delegate invitation</a>"));
        assertFalse(html.contains("Alice <Example>"));
    }

    @Test
    public void acceptedSenderNotificationShowsPublicNameAndLinkedOrcid() {
        when(recordNameManagerReadOnly.fetchDisplayablePublicName(RECIPIENT)).thenReturn("Tom <Sawyer>");
        DelegateInvitationEntity invitation = invitation("tom@example.org");
        invitation.setStatus(DelegateInvitationEntity.Status.ACCEPTED);
        messaging.responded(invitation);

        NotificationDelegateEntity sender = saved.get(0);
        assertEquals("Tom <Sawyer> has accepted your account delegate invitation", sender.getSubject());
        assertTrue(sender.getBodyText().contains("Tom <Sawyer> (https://orcid.org/" + RECIPIENT + ") has accepted your invitation to become an account delegate for your ORCID record."));
        assertTrue(sender.getBodyText().contains("They have been added to your list of trusted individuals"));
        assertTrue(sender.getBodyHtml().contains("<strong>Tom &lt;Sawyer&gt;</strong>"));
        assertTrue(sender.getBodyHtml().contains("href=\"https://orcid.org/" + RECIPIENT + "\">https://orcid.org/" + RECIPIENT + "</a>"));
        assertFalse(sender.getBodyHtml().contains("Tom <Sawyer>"));
    }

    @Test
    public void acceptedSenderNotificationUsesTranslatedPrivateNameAndLinkedOrcid() {
        DelegateInvitationEntity invitation = invitation(null);
        invitation.setStatus(DelegateInvitationEntity.Status.ACCEPTED);
        messaging.responded(invitation);

        assertTrue(saved.get(0).getSubject().startsWith("Name is private"));
        assertTrue(saved.get(0).getBodyText().contains("Name is private (https://orcid.org/" + RECIPIENT + ")"));
        assertTrue(saved.get(0).getBodyHtml().contains("href=\"https://orcid.org/" + RECIPIENT + "\""));
        assertTrue(saved.get(0).getBodyHtml().contains("<strong>Name is private</strong>"));
    }

    @Test
    public void acceptedRecipientConfirmationShowsSenderAndDelegateInformationSafely() {
        when(recordNameManagerReadOnly.fetchDisplayablePublicName(SENDER)).thenReturn("Alice <Example>");
        DelegateInvitationEntity invitation = invitation(null);
        invitation.setStatus(DelegateInvitationEntity.Status.ACCEPTED);
        messaging.responded(invitation);

        NotificationDelegateEntity recipient = saved.get(1);
        assertEquals("You have accepted an account delegate invitation from Alice <Example>", recipient.getSubject());
        assertTrue(recipient.getBodyText().contains("You have accepted an account delegate invitation from Alice <Example> (https://orcid.org/" + SENDER + ")."));
        assertTrue(recipient.getBodyText().contains("change Alice <Example>'s ORCID record"));
        assertTrue(recipient.getBodyText().contains("https://support.orcid.org/hc/articles/360006973613"));
        assertTrue(recipient.getBodyHtml().contains("<strong>Alice &lt;Example&gt;</strong>"));
        assertTrue(recipient.getBodyHtml().contains("href=\"https://orcid.org/" + SENDER + "\">https://orcid.org/" + SENDER + "</a>"));
        assertTrue(recipient.getBodyHtml().contains("href=\"https://support.orcid.org/hc/articles/360006973613\">"));
        assertFalse(recipient.getBodyHtml().contains("Alice <Example>"));
    }

    @Test
    public void acceptedRecipientConfirmationUsesTranslatedPrivateNameAndLinkedOrcid() {
        DelegateInvitationEntity invitation = invitation(null);
        invitation.setStatus(DelegateInvitationEntity.Status.ACCEPTED);
        messaging.responded(invitation);

        assertTrue(saved.get(1).getSubject().contains("Name is private"));
        assertTrue(saved.get(1).getBodyText().contains("Name is private (https://orcid.org/" + SENDER + ")"));
        assertTrue(saved.get(1).getBodyHtml().contains("href=\"https://orcid.org/" + SENDER + "\""));
        assertTrue(saved.get(1).getBodyHtml().contains("<strong>Name is private</strong>"));
    }

    @Test
    public void declinedRecipientConfirmationShowsSenderSafely() {
        when(recordNameManagerReadOnly.fetchDisplayablePublicName(SENDER)).thenReturn("Alice <Example>");
        DelegateInvitationEntity invitation = invitation(null);
        invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
        messaging.responded(invitation);

        NotificationDelegateEntity recipient = saved.get(1);
        assertEquals("You have declined an account delegate invitation from Alice <Example>", recipient.getSubject());
        assertTrue(recipient.getBodyText().contains("Alice <Example> (https://orcid.org/" + SENDER + ")"));
        assertTrue(recipient.getBodyText().contains("They have been informed that you have declined."));
        assertTrue(recipient.getBodyHtml().contains("<strong>Alice &lt;Example&gt;</strong>"));
        assertTrue(recipient.getBodyHtml().contains("href=\"https://orcid.org/" + SENDER + "\">https://orcid.org/" + SENDER + "</a>"));
        assertFalse(recipient.getBodyHtml().contains("Alice <Example>"));
    }

    @Test
    public void declinedRecipientConfirmationUsesTranslatedPrivateNameAndLinkedOrcid() {
        DelegateInvitationEntity invitation = invitation(null);
        invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
        messaging.responded(invitation);

        NotificationDelegateEntity recipient = saved.get(1);
        assertTrue(recipient.getSubject().contains("Name is private"));
        assertTrue(recipient.getBodyText().contains("Name is private (https://orcid.org/" + SENDER + ")"));
        assertTrue(recipient.getBodyHtml().contains("href=\"https://orcid.org/" + SENDER + "\""));
        assertTrue(recipient.getBodyHtml().contains("<strong>Name is private</strong>"));
    }

    @Test
    public void declinedSenderNotificationShowsPublicNameAndLinkedOrcid() {
        when(recordNameManagerReadOnly.fetchDisplayablePublicName(RECIPIENT)).thenReturn("Tom <Sawyer>");
        DelegateInvitationEntity invitation = invitation(null);
        invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
        messaging.responded(invitation);

        NotificationDelegateEntity sender = saved.get(0);
        assertEquals("Tom <Sawyer> has declined your account delegate invitation", sender.getSubject());
        assertTrue(sender.getBodyText().contains("Tom <Sawyer> (https://orcid.org/" + RECIPIENT + ") has declined your invitation to become an account delegate for your ORCID record."));
        assertTrue(sender.getBodyHtml().contains("<strong>Tom &lt;Sawyer&gt;</strong>"));
        assertTrue(sender.getBodyHtml().contains("href=\"https://orcid.org/" + RECIPIENT + "\">https://orcid.org/" + RECIPIENT + "</a>"));
        assertFalse(sender.getBodyHtml().contains("Tom <Sawyer>"));
    }

    @Test
    public void declinedSenderEmailNotificationDoesNotExposeRecipientIdentity() {
        DelegateInvitationEntity invitation = invitation("tom+<test>@example.org");
        invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
        messaging.responded(invitation);

        NotificationDelegateEntity sender = saved.get(0);
        assertEquals("tom+<test>@example.org has declined your account delegate invitation", sender.getSubject());
        assertTrue(sender.getBodyText().contains("tom+<test>@example.org has declined your invitation to become an account delegate for your ORCID record."));
        assertTrue(sender.getBodyHtml().contains("<strong>tom+&lt;test&gt;@example.org</strong>"));
        assertFalse(sender.getBodyHtml().contains(RECIPIENT));
        assertFalse(sender.getBodyText().contains(RECIPIENT));
    }

    @Test
    public void declinedSenderNotificationUsesTranslatedPrivateNameAndLinkedOrcid() {
        DelegateInvitationEntity invitation = invitation(null);
        invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
        messaging.responded(invitation);

        assertTrue(saved.get(0).getSubject().startsWith("Name is private"));
        assertTrue(saved.get(0).getBodyText().contains("Name is private (https://orcid.org/" + RECIPIENT + ")"));
        assertTrue(saved.get(0).getBodyHtml().contains("href=\"https://orcid.org/" + RECIPIENT + "\""));
        assertTrue(saved.get(0).getBodyHtml().contains("<strong>Name is private</strong>"));
    }

    @Test
    public void responsesProduceTwoNonActionableMessages() {
        for (DelegateInvitationEntity.Status status : new DelegateInvitationEntity.Status[]{
                DelegateInvitationEntity.Status.ACCEPTED, DelegateInvitationEntity.Status.DECLINED}) {
            saved.clear();
            DelegateInvitationEntity invitation = invitation("other@example.org");
            invitation.setStatus(status);
            messaging.responded(invitation);
            assertEquals(2, saved.size());
            assertTrue(saved.get(0).getBodyText().contains(status == DelegateInvitationEntity.Status.ACCEPTED ? "accepted" : "declined"));
            assertEquals(RECIPIENT, saved.get(1).getOrcid());
            assertTrue(saved.get(1).isSendable());
            assertFalse(saved.get(1).getBodyHtml().contains(TOKEN));
        }
    }

    @Test
    public void senderCreationAndDeclineUseLookupSpecificIdentity() {
        String entered = "other+<tag>@example.org";
        for (DelegateInvitationEntity.LookupType type : DelegateInvitationEntity.LookupType.values()) {
            DelegateInvitationEntity invitation = invitation(type == DelegateInvitationEntity.LookupType.EMAIL ? entered : null);
            for (boolean decline : new boolean[]{false, true}) {
                saved.clear();
                if (decline) {
                    invitation.setStatus(DelegateInvitationEntity.Status.DECLINED);
                    messaging.responded(invitation);
                } else {
                    messaging.created(invitation, TOKEN);
                }
                NotificationDelegateEntity sender = saved.get(0);
                String expected = type == DelegateInvitationEntity.LookupType.EMAIL ? entered : RECIPIENT;
                assertTrue(sender.getBodyText(), sender.getBodyText().contains(expected));
                assertFalse(sender.getBodyText().contains("Primary@example.org"));
                assertFalse(sender.getBodyHtml().contains("Primary@example.org"));
                assertFalse(sender.getBodyText().contains(type == DelegateInvitationEntity.LookupType.EMAIL ? RECIPIENT : entered));
                assertFalse(sender.getBodyHtml().contains(type == DelegateInvitationEntity.LookupType.EMAIL ? RECIPIENT : entered));
                if (type == DelegateInvitationEntity.LookupType.EMAIL) {
                    assertTrue(sender.getBodyHtml().contains("other+&lt;tag&gt;@example.org"));
                } else {
                    assertTrue(sender.getBodyHtml().contains(RECIPIENT));
                }
                assertFalse(saved.get(1).getBodyText().contains(entered));
                assertFalse(saved.get(1).getBodyHtml().contains("Primary@example.org"));
            }
        }
    }


    private DelegateInvitationEntity invitation(String enteredEmail) {
        DelegateInvitationEntity invitation = new DelegateInvitationEntity();
        invitation.setSenderOrcid(SENDER);
        invitation.setRecipientOrcid(RECIPIENT);
        invitation.setEnteredEmail(enteredEmail);
        invitation.setStatus(DelegateInvitationEntity.Status.PENDING);
        return invitation;
    }
}