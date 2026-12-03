package org.orcid.frontend.web.controllers;

import java.io.UnsupportedEncodingException;
import java.util.*;
import java.util.stream.Collectors;

import jakarta.annotation.Resource;
import jakarta.persistence.NoResultException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.commons.codec.binary.Base64;
import org.apache.commons.lang.StringUtils;
import org.codehaus.jettison.json.JSONException;
import org.codehaus.jettison.json.JSONObject;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.orcid.core.constants.EmailConstants;
import org.orcid.core.crypto.OrcidCheckDigitGenerator;
import org.orcid.core.manager.*;
import org.orcid.core.manager.v3.*;
import org.orcid.core.manager.v3.AddressManager;
import org.orcid.core.manager.v3.BiographyManager;
import org.orcid.core.manager.v3.NotificationManager;
import org.orcid.core.manager.v3.RecordNameManager;
import org.orcid.core.manager.v3.read_only.*;
import org.orcid.core.togglz.Features;
import org.orcid.core.utils.JsonUtils;
import org.orcid.core.utils.OrcidRequestUtil;
import org.orcid.core.utils.cache.redis.RedisClient;
import org.orcid.core.utils.v3.OrcidIdentifierUtils;
import org.orcid.frontend.email.RecordEmailSender;
import org.orcid.frontend.service.TrustedPartiesService;
import org.orcid.frontend.web.util.CommonPasswords;
import org.orcid.frontend.web.util.PasswordConstants;
import org.orcid.jaxb.model.v3.release.record.Addresses;
import org.orcid.jaxb.model.v3.release.record.Biography;
import org.orcid.jaxb.model.v3.release.record.Emails;
import org.orcid.jaxb.model.v3.release.record.Name;
import org.orcid.jaxb.model.v3.release.record.Affiliation;
import org.orcid.persistence.jpa.entities.*;
import org.orcid.pojo.*;
import org.orcid.pojo.ajaxForm.*;
import org.orcid.frontend.spring.session.redis.OrcidRedisIndexedSessionRepository;
import org.orcid.utils.ExpiringLinkService;
import org.orcid.utils.OrcidStringUtils;
import org.orcid.utils.alerting.SlackManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.validation.MapBindingResult;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.ModelAndView;

/**
 * @author Declan Newman (declan) Date: 22/02/2012
 */
@Controller("manageProfileController")
@RequestMapping(value = { "/account" })
public class ManageProfileController extends BaseWorkspaceController {

    private static final Logger log = LoggerFactory.getLogger(ManageProfileController.class);

    @Resource
    private EncryptionManager encryptionManager;

    @Resource(name = "profileEntityManagerReadOnlyV3")
    private ProfileEntityManagerReadOnly profileEntityManagerReadOnly;

    @Resource(name = "affiliationsManagerReadOnlyV3")
    private AffiliationsManagerReadOnly affiliationsManagerReadOnly;

    @Resource(name = "delegateInvitationManager")
    private DelegateInvitationManager delegateInvitationManager;
    
    @Resource
    private GivenPermissionToManager givenPermissionToManager;

    @Resource(name = "profileEmailDomainManagerReadOnly")
    private ProfileEmailDomainManagerReadOnly profileEmailDomainManagerReadOnly;

    @Resource(name = "profileEmailDomainManager")
    private ProfileEmailDomainManager profileEmailDomainManager;
    
    @Resource
    private UserConnectionManager userConnectionManager;

    @Resource
    private ProfileEntityCacheManager profileEntityCacheManager;

    @Resource(name = "addressManagerV3")
    private AddressManager addressManager;

    @Resource(name = "biographyManagerV3")
    private BiographyManager biographyManager;
    
    @Resource(name = "recordNameManagerV3")
    private RecordNameManager recordNameManager;
    
    @Resource(name = "recordNameManagerReadOnlyV3")
    private RecordNameManagerReadOnly recordNameManagerReadOnlyV3;
    
    @Resource
    private PreferenceManager preferenceManager;

    @Resource
    private GivenPermissionToManagerReadOnly givenPermissionToManagerReadOnly;

    @Resource
    private TwoFactorAuthenticationManager twoFactorAuthenticationManager;

    @Resource
    private BackupCodeManager backupCodeManager;

    @Resource
    private RecordEmailSender recordEmailSender;
    
    @Resource
    private SlackManager slackManager;
    
    @Resource(name = "notificationManagerV3")
    private NotificationManager notificationManager;

    @Resource(name = "profileInterstitialFlagManagerReadOnly")
    private ProfileInterstitialFlagManagerReadOnly profileInterstitialFlagManagerReadOnly;

    @Resource(name = "profileInterstitialFlagManager")
    private ProfileInterstitialFlagManager profileInterstitialFlagManager;

    @Resource
    private ExpiringLinkService expiringLinkService;

    @Resource
    private RedisClient redisClient;

    @Resource(name = "sessionRepository")
    private OrcidRedisIndexedSessionRepository sessionRepository;

    @Resource
    private TrustedPartiesService trustedPartiesService;

    @Resource
    private InstitutionalSignInManager institutionalSignInManager;
    @Autowired
    private ProfileHistoryEventManager profileHistoryEventManager;

    @RequestMapping
    public ModelAndView manageProfile() {
        return new ModelAndView("manage");
    }

    @Value("${org.orcid.security.two_factor.token_ttl:1800}")
    private int twoFactorTokenTtl;
    
    @RequestMapping(value = "/delegate-invitations/search.json", method = RequestMethod.POST)
    public @ResponseBody DelegateInvitationSearchResult searchDelegateInvitation(@RequestBody DelegateInvitationSearchRequest request) {
        return resolveDelegateInvitationTarget(request, getCurrentUserOrcid()).getSearchResult();
    }

    @RequestMapping(value = "/delegate-invitations/send.json", method = RequestMethod.POST)
    public @ResponseBody DelegateInvitationActionResult sendDelegateInvitation(@RequestBody DelegateInvitationSearchRequest request) {
        DelegateInvitationTarget target = resolveDelegateInvitationTarget(request, getCurrentUserOrcid());
        if (!"FOUND".equals(target.getSearchResult().getStatus())) {
            return new DelegateInvitationActionResult(target.getSearchResult().getStatus());
        }

        DelegateInvitationEntity.LookupType lookupType = DelegateInvitationEntity.LookupType.valueOf(target.getSearchResult().getLookupType());
        DelegateInvitationManager.CreationResult result = delegateInvitationManager.createInvitation(getCurrentUserOrcid(), target.getRecipientOrcid(), lookupType,
                lookupType == DelegateInvitationEntity.LookupType.EMAIL ? target.getSearchResult().getEmailAddress() : null);
        return new DelegateInvitationActionResult(result.getStatus() == DelegateInvitationManager.CreationStatus.CREATED ? "SENT" : result.getStatus().name());
    }

    @RequestMapping(value = "/delegate-invitations/respond.json", method = RequestMethod.POST)
    public @ResponseBody DelegateInvitationActionResult respondToDelegateInvitation(@RequestBody DelegateInvitationActionRequest request) {
        if (request == null || StringUtils.isBlank(request.getDecision())) {
            return new DelegateInvitationActionResult("INVALID");
        }
        DelegateInvitationManager.Decision decision;
        try {
            decision = DelegateInvitationManager.Decision.valueOf(request.getDecision().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return new DelegateInvitationActionResult("INVALID");
        }
        String currentOrcid = getCurrentUserOrcid();
        String senderOrcid = delegateInvitationManager.findSenderOrcidByToken(request.getInvitationToken(), currentOrcid);
        DelegateInvitationManager.ResponseResult responseResult = delegateInvitationManager.respond(request.getInvitationToken(), currentOrcid, decision);
        DelegateInvitationActionResult result = new DelegateInvitationActionResult(responseResult.name());
        if (senderOrcid != null && (responseResult == DelegateInvitationManager.ResponseResult.ACCEPTED
                || responseResult == DelegateInvitationManager.ResponseResult.DECLINED)) {
            result.setSenderOrcid(senderOrcid);
            result.setSenderName(getPublicName(senderOrcid));
        }
        return result;
    }

    @RequestMapping(value = "/delegate-invitations/notices.json", method = RequestMethod.GET)
    public @ResponseBody List<DelegateInvitationNotice> getDelegateInvitationNotices() {
        List<DelegateInvitationNotice> notices = new ArrayList<>();
        for (DelegateInvitationEntity invitation : delegateInvitationManager.getUnacknowledgedNotices(getCurrentUserOrcid())) {
            DelegateInvitationNotice notice = new DelegateInvitationNotice();
            notice.setInvitationId(invitation.getId());
            notice.setStatus(invitation.getStatus().name());
            notice.setLookupType(invitation.getLookupType().name());
            notice.setEnteredEmail(invitation.getEnteredEmail());
            if (invitation.getStatus() == DelegateInvitationEntity.Status.ACCEPTED
                    || ((invitation.getStatus() == DelegateInvitationEntity.Status.DECLINED
                            || invitation.getStatus() == DelegateInvitationEntity.Status.EXPIRED)
                            && invitation.getLookupType() == DelegateInvitationEntity.LookupType.ORCID)) {
                notice.setRecipientOrcid(invitation.getRecipientOrcid());
                notice.setRecipientName(getPublicName(invitation.getRecipientOrcid()));
            }
            notice.setLastModified(invitation.getLastModified());
            notices.add(notice);
        }
        return notices;
    }

    @RequestMapping(value = "/delegate-invitations/notices/acknowledge.json", method = RequestMethod.POST)
    public @ResponseBody DelegateInvitationActionResult acknowledgeDelegateInvitationNotice(@RequestBody DelegateInvitationActionRequest request) {
        if (request == null || !delegateInvitationManager.acknowledgeNotice(getCurrentUserOrcid(), request.getInvitationId())) {
            return new DelegateInvitationActionResult("NOT_FOUND");
        }
        return new DelegateInvitationActionResult("ACKNOWLEDGED");
    }

    private DelegateInvitationTarget resolveDelegateInvitationTarget(DelegateInvitationSearchRequest request, String senderOrcid) {
        DelegateInvitationSearchResult searchResult = new DelegateInvitationSearchResult();
        if (request == null || StringUtils.isBlank(request.getLookupType()) || StringUtils.isBlank(request.getValue())) {
            searchResult.setStatus("INVALID");
            return new DelegateInvitationTarget(searchResult, null);
        }

        String lookupTypeValue = request.getLookupType().trim().toUpperCase(Locale.ROOT);
        String value = request.getValue().trim();
        String recipientOrcid;
        DelegateInvitationEntity.LookupType lookupType;
        if (DelegateInvitationEntity.LookupType.ORCID.name().equals(lookupTypeValue)) {
            String normalizedOrcid = value.toUpperCase(Locale.ROOT);
            if (!OrcidStringUtils.isValidOrcid(normalizedOrcid) || !OrcidCheckDigitGenerator.validate(normalizedOrcid)) {
                searchResult.setStatus("INVALID");
                return new DelegateInvitationTarget(searchResult, null);
            }
            lookupType = DelegateInvitationEntity.LookupType.ORCID;
            recipientOrcid = normalizedOrcid;
        } else if (DelegateInvitationEntity.LookupType.EMAIL.name().equals(lookupTypeValue)) {
            if (!OrcidStringUtils.isEmailValid(value)) {
                searchResult.setStatus("INVALID");
                return new DelegateInvitationTarget(searchResult, null);
            }
            EmailEntity emailEntity = emailManager.find(value);
            if (emailEntity == null || StringUtils.isBlank(emailEntity.getOrcid())) {
                searchResult.setStatus("NOT_FOUND");
                return new DelegateInvitationTarget(searchResult, null);
            }
            lookupType = DelegateInvitationEntity.LookupType.EMAIL;
            recipientOrcid = emailEntity.getOrcid();
        } else {
            searchResult.setStatus("INVALID");
            return new DelegateInvitationTarget(searchResult, null);
        }

        if (!Boolean.TRUE.equals(profileEntityManagerReadOnly.isOrcidValidAsDelegate(recipientOrcid))) {
            searchResult.setStatus("NOT_FOUND");
            return new DelegateInvitationTarget(searchResult, null);
        }

        searchResult.setLookupType(lookupType.name());
        DelegateInvitationManager.Eligibility eligibility = delegateInvitationManager.checkEligibility(senderOrcid, recipientOrcid);
        if (eligibility != DelegateInvitationManager.Eligibility.AVAILABLE) {
            searchResult.setStatus(eligibility.name());
            return new DelegateInvitationTarget(searchResult, null);
        }

        searchResult.setStatus("FOUND");
        if (lookupType == DelegateInvitationEntity.LookupType.EMAIL) {
            searchResult.setEmailAddress(value);
        } else {
            searchResult.setOrcid(recipientOrcid);
            searchResult.setPublicName(getPublicName(recipientOrcid));
            searchResult.setHighlightedAffiliation(getPublicFeaturedAffiliation(recipientOrcid));
            searchResult.setPublicRecordUrl(orcidUrlManager.getPubBaseUrl().replaceAll("/+$", "") + "/" + recipientOrcid);
        }
        return new DelegateInvitationTarget(searchResult, recipientOrcid);
    }

    private String getPublicName(String orcid) {
        return recordNameManagerReadOnlyV3.fetchDisplayablePublicName(orcid);
    }

    private String getPublicFeaturedAffiliation(String orcid) {
        Long featuredPutCode = affiliationsManagerReadOnly.getFeaturedFlag(orcid);
        if (featuredPutCode == null) {
            return null;
        }
        for (Affiliation affiliation : affiliationsManagerReadOnly.getAffiliations(orcid)) {
            if (featuredPutCode.equals(affiliation.getPutCode()) && affiliation.getVisibility() == org.orcid.jaxb.model.v3.release.common.Visibility.PUBLIC
                    && affiliation.getOrganization() != null && StringUtils.isNotBlank(affiliation.getOrganization().getName())) {
                List<String> affiliationParts = new ArrayList<>();
                if (StringUtils.isNotBlank(affiliation.getRoleTitle())) {
                    affiliationParts.add(affiliation.getRoleTitle());
                }
                if (StringUtils.isNotBlank(affiliation.getDepartmentName())) {
                    affiliationParts.add(affiliation.getDepartmentName());
                }
                affiliationParts.add(affiliation.getOrganization().getName());
                return String.join(", ", affiliationParts);
            }
        }
        return null;
    }

    private static class DelegateInvitationTarget {
        private final DelegateInvitationSearchResult searchResult;
        private final String recipientOrcid;

        private DelegateInvitationTarget(DelegateInvitationSearchResult searchResult, String recipientOrcid) {
            this.searchResult = searchResult;
            this.recipientOrcid = recipientOrcid;
        }

        private DelegateInvitationSearchResult getSearchResult() {
            return searchResult;
        }

        private String getRecipientOrcid() {
            return recipientOrcid;
        }
    }

    @RequestMapping(value = "/delegates.json", method = RequestMethod.GET)
    public @ResponseBody List<DelegateForm>  getDelegates() {
        String currentOrcid = getCurrentUserOrcid();
        return givenPermissionToManagerReadOnly.findByGiver(currentOrcid, getLastModified(currentOrcid));
    }
    
    
    @RequestMapping(value = "/revokeDelegate.json", method = RequestMethod.POST)
    public @ResponseBody ManageDelegate revokeDelegate(@RequestBody ManageDelegate manageDelegate) {
        givenPermissionToManager.remove(getCurrentUserOrcid(), manageDelegate.getDelegateToManage());
        return manageDelegate;
    }
    
    @RequestMapping(value = "/revokeOwnPermission.json", method = RequestMethod.POST)
    public @ResponseBody ManageDelegate revokeOwnDelegate(@RequestBody ManageDelegate manageDelegate) {
        givenPermissionToManager.remove(manageDelegate.getDelegateToManage(),getCurrentUserOrcid());
        notificationManager.sendRevokeNotificationToUserGrantingPermission(manageDelegate.getDelegateToManage(),getCurrentUserOrcid());
        return manageDelegate;
    }

    @RequestMapping(value = "/socialAccounts.json", method = RequestMethod.GET)
    public @ResponseBody List<UserconnectionEntity> getSocialAccountsJson(HttpServletRequest request) {
        String orcid = getCurrentUserOrcid();
        List<UserconnectionEntity> userConnectionEntities = userConnectionManager.findByOrcid(orcid);
        return userConnectionEntities;
    }

    @RequestMapping(value = "/revokeSocialAccount.json", method = RequestMethod.POST)
    public @ResponseBody ManageSocialAccount revokeSocialAccount(@RequestBody ManageSocialAccount manageSocialAccount) {
        ProfileEntity profile = profileEntityCacheManager.retrieve(getCurrentUserOrcid());

        if (manageSocialAccount.getPassword() == null || !encryptionManager.hashMatches(manageSocialAccount.getPassword(), profile.getEncryptedPassword())) {
            manageSocialAccount.setInvalidPassword(true);
            return manageSocialAccount;
        }
        if (!twoFactorAuthenticationManager.validateTwoFactorAuthForm(getCurrentUserOrcid(), manageSocialAccount)) {
            return manageSocialAccount;
        }

        String orcid = getEffectiveUserOrcid();
        UserconnectionEntity entityToDelete = userConnectionManager.findByProviderIdAndProviderUserId(manageSocialAccount.getId().getProvideruserid(), manageSocialAccount.getId().getProviderid());
        userConnectionManager.remove(orcid, manageSocialAccount.getId());
        try {
            // Notify user the alternate sign in account was removed
            if(entityToDelete == null) {
                log.error("Unable to notify user about institutional account removal, entityToDelete is null");
                log.error("Account not found with provider user id: " + manageSocialAccount.getId().getProvideruserid() + " and provider id: " +  manageSocialAccount.getId().getProviderid());
                return manageSocialAccount;
            }
            String userConnectionName = StringUtils.isBlank(entityToDelete.getDisplayname()) ? institutionalSignInManager.getInstitutionName(entityToDelete.getId().getProviderid()) : entityToDelete.getDisplayname();
            recordEmailSender.alternateSignInAccountRemoved(getCurrentUserOrcid(), userConnectionName);
        } catch (Exception e) {
            log.error("Unable to notify user about institutional account removal", e);
        }

        manageSocialAccount.setSuccess(true);
        return manageSocialAccount;
    }

    @RequestMapping(value = "/revoke-application.json", method = RequestMethod.POST)
    public @ResponseBody boolean revokeApplication(@RequestParam("clientId") String clientId) {
        if(StringUtils.isNotBlank(clientId)) {
            trustedPartiesService.disableClientAccess(clientId, getCurrentUserOrcid());
        }
        return true;
    }

    @RequestMapping(value = "/preferences.json", method = RequestMethod.GET)
    public @ResponseBody Map<String, Object> getDefaultPreference(HttpServletRequest request) {
        Map<String, Object> preferences = new HashMap<String, Object>();
        
        ProfileEntity entity = profileEntityCacheManager.retrieve(getCurrentUserOrcid());
        preferences.put("default_visibility", entity.getActivitiesVisibilityDefault());
        preferences.put("developer_tools_enabled", entity.getEnableDeveloperTools());
        return preferences;
    }
    
    @RequestMapping(value = "/default_visibility.json", method = RequestMethod.POST)
    public @ResponseBody String setDefaultVisibility(@RequestBody String defaultVisibility) throws IllegalArgumentException {
        try {
            org.orcid.jaxb.model.common_v2.Visibility visibility = org.orcid.jaxb.model.common_v2.Visibility.fromValue(defaultVisibility); 
            if(org.orcid.jaxb.model.common_v2.Visibility.REGISTERED_ONLY.equals(visibility) || org.orcid.jaxb.model.common_v2.Visibility.SYSTEM.equals(visibility)) {
                throw new IllegalArgumentException();
            }
            preferenceManager.updateDefaultVisibility(getCurrentUserOrcid(), visibility);
        } catch(IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid visibility provided: " + defaultVisibility);
        }
        
        return "{\"status\": \"" + defaultVisibility + "\"}";
    }
    
    @RequestMapping(value = { "/change-password.json" }, method = RequestMethod.GET)
    public @ResponseBody ChangePassword getChangedPasswordJson(HttpServletRequest request) {
        return new ChangePassword();        
    }

    @RequestMapping(value = { "/change-password.json" }, method = RequestMethod.POST)
    public @ResponseBody ChangePassword changedPasswordJson(HttpServletRequest request, @RequestBody ChangePassword cp) {
        List<String> errors = new ArrayList<String>();
        ProfileEntity profile = profileEntityCacheManager.retrieve(getCurrentUserOrcid());

        if (cp.getPassword() == null || !cp.getPassword().matches(PasswordConstants.ORCID_PASSWORD_REGEX)) {
            errors.add(getMessage("Pattern.registrationForm.passwordRequirement"));
        } else if (!cp.getPassword().equals(cp.getRetypedPassword())) {
            errors.add(getMessage("FieldMatch.registrationForm"));
        } 

        if (CommonPasswords.passwordIsCommon(cp.getPassword())) {
            errors.add(getMessage("password.too_common", cp.getPassword()));
        }

        if (cp.getOldPassword() == null || !encryptionManager.hashMatches(cp.getOldPassword(), profile.getEncryptedPassword())) {
            cp.setInvalidPassword(true);
            errors.add(getMessage("orcid.frontend.change.password.current_password_incorrect"));
        }

        final String password = cp.getPassword();
        if (password != null && !password.isEmpty()) {
            List<org.orcid.jaxb.model.v3.release.record.Email> userEmails = emailManager.getEmails(getCurrentUserOrcid()).getEmails();
            for (org.orcid.jaxb.model.v3.release.record.Email emailObj : userEmails) {
                String email = emailObj.getEmail();
                if (email != null && !email.isEmpty() && password.contains(email)) {
                    cp.setPasswordContainsEmail(true);
                    return cp;
                }
            }
        }

        cp.setErrors(errors);
        if (!twoFactorAuthenticationManager.validateTwoFactorAuthForm(getCurrentUserOrcid(), cp)) {
            return cp;
        }

        if (errors.size() == 0) {            
            profileEntityManager.updatePassword(getCurrentUserOrcid(), cp.getPassword());
            jakarta.servlet.http.HttpSession currentSession = request.getSession(false);
            sessionRepository.evictSessionsKeepCurrent(getCurrentUserOrcid(), currentSession == null ? null : currentSession.getId());
            if(Features.SEND_EMAIL_ON_RESET_PASSWORD.isActive()) {
                recordEmailSender.sendOrcidSecurityResetPasswordEmail(getCurrentUserOrcid());
            }
            //reset the lock fields
            profileEntityManager.resetSigninLock(getCurrentUserOrcid());
            profileEntityCacheManager.remove(getCurrentUserOrcid());
            cp.setSuccess(true);
        }
        return cp;
    }

    @RequestMapping(value = "/deprecate-profile.json")
    public @ResponseBody DeprecateProfile getDeprecateProfile() {
        return new DeprecateProfile();
    }

    @RequestMapping(value = "/validate-deprecate-profile.json", method = RequestMethod.POST)
    public @ResponseBody DeprecateProfile validateDeprecateProfile(@RequestBody DeprecateProfile deprecateProfile) {
        deprecateProfile.setSuccess(false);
        validateFormData(deprecateProfile);
        if (!deprecateProfile.getErrors().isEmpty()) {
            return deprecateProfile;
        }

        String currentUserOrcid = getCurrentUserOrcid();
        ProfileEntity primaryEntity = profileEntityCacheManager.retrieve(currentUserOrcid);
        ProfileEntity deprecatingEntity = getDeprecatingEntity(deprecateProfile);
        
        validateDeprecatingEntity(deprecatingEntity, primaryEntity, deprecateProfile);
        if (deprecateProfile.getErrors() != null && !deprecateProfile.getErrors().isEmpty()) {
            return deprecateProfile;
        }
        
        validateNonDeprecatingEntity(deprecateProfile, primaryEntity);
        if (deprecateProfile.getErrors() != null && !deprecateProfile.getErrors().isEmpty()) {
            return deprecateProfile;
        }

        validateDeprecateAccountRequest(deprecateProfile, deprecatingEntity);
        if (deprecateProfile.getErrors() != null && !deprecateProfile.getErrors().isEmpty()) {
            return deprecateProfile;
        }

        if (!twoFactorAuthenticationManager.validateTwoFactorAuthForm(deprecatingEntity.getId(), deprecateProfile)) {
            return deprecateProfile;
        }

        Emails deprecatingEmails = emailManager.getEmails(deprecatingEntity.getId());
        Emails primaryEmails = emailManager.getEmails(primaryEntity.getId());
                
        String primaryOrcid = primaryEntity.getId();
        String deprecatingOrcid = deprecatingEntity.getId();
        
        String primaryAccountName = recordNameManagerReadOnlyV3.fetchDisplayablePublicName(primaryOrcid);
        String deprecatingAccountName = recordNameManagerReadOnlyV3.fetchDisplayablePublicName(deprecatingOrcid);
        deprecateProfile.setPrimaryAccountName(primaryAccountName);
        deprecateProfile.setPrimaryOrcid(currentUserOrcid);
        deprecateProfile.setDeprecatingAccountName(deprecatingAccountName);
        deprecateProfile.setDeprecatingOrcid(deprecatingEntity.getId());

        if (deprecatingEmails != null) {
            deprecateProfile.setDeprecatingEmails(
                    deprecatingEmails.getEmails().stream().map(e -> e.getEmail()).collect(Collectors.toList()));
        }
        if (primaryEmails != null) {
            deprecateProfile.setPrimaryEmails(
                    primaryEmails.getEmails().stream().map(e -> e.getEmail()).collect(Collectors.toList()));
        }

        deprecateProfile.setSuccess(true);
        String twoFactorToken = UUID.randomUUID().toString();
        redisClient.set(deprecatingEntity.getId() + "_two-factor-token", twoFactorToken, twoFactorTokenTtl);
        deprecateProfile.setTwoFactorToken(twoFactorToken);

        return deprecateProfile;
    }

    @RequestMapping(value = "/confirm-deprecate-profile.json", method = RequestMethod.POST)
    public @ResponseBody DeprecateProfile confirmDeprecateProfile(@RequestBody DeprecateProfile deprecateProfile) {
        deprecateProfile.setSuccess(false);
        validateFormData(deprecateProfile);
        if (deprecateProfile.getErrors() != null && !deprecateProfile.getErrors().isEmpty()) {
            return deprecateProfile;
        }
        
        ProfileEntity primaryEntity = profileEntityCacheManager.retrieve(getCurrentUserOrcid());
        ProfileEntity deprecatingEntity = getDeprecatingEntity(deprecateProfile);

        validateDeprecatingEntity(deprecatingEntity, primaryEntity, deprecateProfile);
        if (deprecateProfile.getErrors() != null && !deprecateProfile.getErrors().isEmpty()) {
            return deprecateProfile;
        }

        validateNonDeprecatingEntity(deprecateProfile, primaryEntity);
        if (deprecateProfile.getErrors() != null && !deprecateProfile.getErrors().isEmpty()) {
            return deprecateProfile;
        }
        
        validateDeprecateAccountRequest(deprecateProfile, deprecatingEntity);
        if (deprecateProfile.getErrors() != null && !deprecateProfile.getErrors().isEmpty()) {
            return deprecateProfile;
        }

        if (twoFactorAuthenticationManager.userUsing2FA(deprecatingEntity.getId())) {
            String storedToken = redisClient.get(deprecatingEntity.getId() + "_two-factor-token");
            if (storedToken == null || !storedToken.equals(deprecateProfile.getTwoFactorToken())) {
                deprecateProfile.setTwoFactorToken("");
                return deprecateProfile;
            }
        }


        Emails deprecatedAccountEmails = emailManager.getEmails(deprecatingEntity.getId());

        boolean deprecated = profileEntityManager.deprecateProfile(deprecatingEntity.getId(), primaryEntity.getId(), ProfileEntity.USER_DRIVEN_DEPRECATION, null);
        if (!deprecated) {
            deprecateProfile.setErrors(Arrays.asList(getMessage("deprecate_orcid.problem_deprecating")));
        }

        if (deprecated) {
            sessionRepository.evictSessionsForOrcid(deprecatingEntity.getId());
            redisClient.remove(deprecatingEntity.getId() + "_two-factor-token");
            if (Features.SEND_EMAIL_ON_DEPRECATE_RECORD.isActive()) {
                recordEmailSender.sendOrcidSecurityDeprecatedEmail(deprecateProfile.getPrimaryOrcid(), deprecateProfile.getDeprecatingOrcid(), deprecatedAccountEmails);
            }
        }
        deprecateProfile.setSuccess(true);
        return deprecateProfile;
    }

    private void validateNonDeprecatingEntity(DeprecateProfile deprecateProfile, ProfileEntity entity) {
       if (entity.getDeprecatedDate() != null) {
           deprecateProfile.setErrors(Arrays.asList(getMessage("deprecate_orcid.this_profile_deprecated", entity.getId())));
       }
       
       if (entity.getDeactivationDate() != null) {
           deprecateProfile.setErrors(Arrays.asList(getMessage("deprecate_orcid.this_profile_deactivated", entity.getId())));
       }
    }

    private void validateDeprecatingEntity(ProfileEntity deprecatingEntity, ProfileEntity primaryEntity, DeprecateProfile deprecateProfile) {
        if (deprecatingEntity == null) {
            deprecateProfile.setErrors(Arrays.asList(getMessage("deprecate_orcid.profile_does_not_exist")));
        } else if (primaryEntity.getId().equals(deprecatingEntity.getId())) {
            deprecateProfile.setErrors(Arrays.asList(getMessage("deprecate_orcid.profile_matches_current")));
        }
    }

    private void validateFormData(DeprecateProfile deprecateProfile) {
        List<String> errors = new ArrayList<>();
        if (deprecateProfile.getPassword() == null || deprecateProfile.getPassword().trim().isEmpty()) {
            errors.add(getMessage("deprecate_orcid.no_password_specified"));
        }
        if (deprecateProfile.getDeprecatingOrcidOrEmail() == null) {
            errors.add(getMessage("deprecate_orcid.no_profile_specified"));
        }
        deprecateProfile.setErrors(errors);
    }

    private void validateDeprecateAccountRequest(DeprecateProfile deprecateProfile, ProfileEntity deprecatingEntity) {
        if (!encryptionManager.hashMatches(deprecateProfile.getPassword(), deprecatingEntity.getEncryptedPassword())) {
            deprecateProfile.setErrors(Arrays.asList(getMessage("check_password_modal.incorrect_password")));
        } else if (deprecatingEntity.getDeprecatedDate() != null) {
            deprecateProfile.setErrors(Arrays.asList(getMessage("deprecate_orcid.already_deprecated", deprecatingEntity.getId())));
        } else if (deprecatingEntity.getDeactivationDate() != null) {
            deprecateProfile.setErrors(Arrays.asList(getMessage("deprecate_orcid.already_deactivated", deprecatingEntity.getId())));
        }
    }

    private ProfileEntity getDeprecatingEntity(DeprecateProfile deprecateProfile) {
        String orcidIdOrEmail = deprecateProfile.getDeprecatingOrcidOrEmail().trim();
        if (deprecateProfile.getDeprecatingOrcidOrEmail().contains("@")) {
            EmailEntity emailEntity = emailManager.find(orcidIdOrEmail);
            if (emailEntity != null) {
                return profileEntityManagerReadOnly.findByOrcid(emailEntity.getOrcid());
            }
        } else {
            if (OrcidStringUtils.getOrcidNumber(orcidIdOrEmail) != null && OrcidStringUtils.isValidOrcid(OrcidStringUtils.getOrcidNumber(orcidIdOrEmail))) {
                try {
                    ProfileEntity profileEntity = profileEntityCacheManager.retrieve(OrcidStringUtils.getOrcidNumber(orcidIdOrEmail));
                    if (profileEntity != null) {
                        return profileEntity;
                    }
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }
        }
        return null;
    }
    
    @RequestMapping(value = "/deactivate/{token}", method = RequestMethod.GET)
    @ResponseBody
    public ExpiringLinkService.VerificationResult verifyDeactivationToken(HttpServletRequest request, HttpServletResponse response, @PathVariable("token") String token) {
        logoutCurrentUser(request, response);
        ExpiringLinkService.VerificationResult tokenVerification = expiringLinkService.verifyToken(token);
        if (tokenVerification.getStatus() == ExpiringLinkService.VerificationStatus.VALID) {
            String orcid = tokenVerification.getClaims().getSubject();
            if (profileEntityManager.isDeactivated(orcid)) {
                return ExpiringLinkService.VerificationResult.invalid();
            }
        }
        return tokenVerification;
    }

    @RequestMapping(value = "/deactivate/{token}", method = RequestMethod.POST)
    @ResponseBody
    public DeactivateOrcid confirmDeactivateOrcid(HttpServletRequest request, HttpServletResponse response, @PathVariable("token") String token, @RequestBody DeactivateOrcid deactivateForm) {
        ExpiringLinkService.VerificationResult verificationResult = expiringLinkService.verifyToken(token);
        deactivateForm.setTokenVerification(verificationResult);
        DeactivateOrcid deactivateResponse = new DeactivateOrcid();
        deactivateResponse.setTokenVerification(verificationResult);
        if (verificationResult.getStatus() != ExpiringLinkService.VerificationStatus.VALID) {
            return deactivateResponse;
        }

        String orcid = verificationResult.getClaims().getSubject();
        ProfileEntity profile = profileEntityCacheManager.retrieve(orcid);
        if (deactivateForm.getPassword() == null || !encryptionManager.hashMatches(deactivateForm.getPassword(), profile.getEncryptedPassword())) {
            deactivateResponse.setInvalidPassword(true);
            return deactivateResponse;
        }
        if (twoFactorAuthenticationManager.userUsing2FA(orcid)) {
            deactivateResponse.setTwoFactorEnabled(true);
            if (deactivateForm.getTwoFactorCode() == null && deactivateForm.getTwoFactorRecoveryCode() == null) {
                return deactivateResponse;
            } else {
                if (deactivateForm.getTwoFactorRecoveryCode() != null && !deactivateForm.getTwoFactorRecoveryCode().isEmpty()) {
                    if (!backupCodeManager.verify(orcid, deactivateForm.getTwoFactorRecoveryCode())) {
                        deactivateResponse.setInvalidTwoFactorRecoveryCode(true);
                        return deactivateResponse;
                    }
                } else if (deactivateForm.getTwoFactorCode() != null && !deactivateForm.getTwoFactorCode().isEmpty()) {
                    if (!twoFactorAuthenticationManager.verificationCodeIsValid(deactivateForm.getTwoFactorCode(), orcid)) {
                        deactivateResponse.setInvalidTwoFactorCode(true);
                        return deactivateResponse;
                    }
                } else {
                    deactivateResponse.setInvalidTwoFactorCode(true);
                    return deactivateResponse;
                }

            }
        }
        if (Features.SEND_EMAIL_ON_DEACTIVATION.isActive()) {
            recordEmailSender.sendOrcidDeactivatedEmail(orcid);
        }
        profileEntityManager.deactivateRecord(orcid);
        sessionRepository.evictSessionsForOrcid(orcid);
        deactivateResponse.setDeactivationSuccessful(true);
        return deactivateResponse;
    }
    
    @RequestMapping(value = "/verifyEmail.json", method = RequestMethod.GET)
    public @ResponseBody Errors verifyEmail(HttpServletRequest request, @RequestParam("email") String email) {  
    	String currentUserOrcid = getCurrentUserOrcid();

        try {
            String emailOwner = emailManagerReadOnly.findOrcidIdByEmail(email);
            if (!currentUserOrcid.equals(emailOwner)) {
                throw new IllegalArgumentException("Invalid email address provided");
            }

            boolean isPrimaryEmail = emailManagerReadOnly.isPrimaryEmail(currentUserOrcid, email);
            if (isPrimaryEmail) {
                request.getSession().setAttribute(EmailConstants.CHECK_EMAIL_VALIDATED, false);
            }

            recordEmailSender.sendVerificationEmail(currentUserOrcid, email, isPrimaryEmail);
        } catch (NoResultException e) {
            log.warn("Trying to verify an email address that is not associated with the current user: " + email);
        } catch (Exception x) {
            log.error("Error sending verification email", x);
        }
        return new Errors();
    }

    @RequestMapping(value = "/delayVerifyEmail.json", method = RequestMethod.GET)
    public @ResponseBody Errors delayVerifyEmail(HttpServletRequest request) {
        request.getSession().setAttribute(EmailConstants.CHECK_EMAIL_VALIDATED, false);
        return new Errors();
    }

    @RequestMapping(value = "/send-deactivate-account.json", method = RequestMethod.POST)
    public @ResponseBody String startDeactivateOrcidAccount(HttpServletRequest request) throws JSONException {
        String currentUserOrcid = getCurrentUserOrcid();
        recordEmailSender.sendOrcidDeactivateEmail(currentUserOrcid);
        String primaryEmail = emailManager.findPrimaryEmail(currentUserOrcid).getEmail();
        JSONObject response = new JSONObject();
        response.put("email", primaryEmail);
        return response.toString();
    }

    @RequestMapping(value = "/emails.json", method = RequestMethod.GET)
    public @ResponseBody org.orcid.pojo.ajaxForm.Emails getEmails(HttpServletRequest request) {                                
        Emails v2Emails = emailManager.getEmails(getCurrentUserOrcid());

        List<ProfileEmailDomainEntity> emailDomains = null;
        if (Features.EMAIL_DOMAINS.isActive()) {
            emailDomains = profileEmailDomainManagerReadOnly.getEmailDomains(getCurrentUserOrcid());
        }
        org.orcid.pojo.ajaxForm.Emails emails = org.orcid.pojo.ajaxForm.Emails.valueOf(v2Emails, emailDomains);
        // Old emails are missing the source name and id -- assign the user as the source
        if (emails.getEmails() != null) {
            for (org.orcid.pojo.ajaxForm.Email email : emails.getEmails()) {
                if (email.getSource() == null && email.getSourceName() == null) {
                    String orcid = getCurrentUserOrcid();
                    String displayName = getPersonDetails(orcid, true).getDisplayName();
                    email.setSource(orcid);
                    email.setSourceName(displayName);
                }
            }
        }
        return emails;
    }

    @RequestMapping(value = "/emails.json", method = RequestMethod.POST)
    public @ResponseBody org.orcid.pojo.ajaxForm.Emails setEmails(HttpServletRequest request,  @RequestBody org.orcid.pojo.ajaxForm.Emails newEmailSet) {
        Emails oldEmailSet = emailManager.getEmails(getCurrentUserOrcid());
        List<org.orcid.jaxb.model.v3.release.record.Email> deletedEmails = new ArrayList<org.orcid.jaxb.model.v3.release.record.Email>();
        List<Email> newEmails = new ArrayList<Email>();
        String orcid = getCurrentUserOrcid();
        List<String> errors = new ArrayList<String>();
        // Used to list emails in security email notification
        EmailListChange emailListChange = new EmailListChange();

        for (org.orcid.pojo.ajaxForm.Email newJsonEmail : newEmailSet.getEmails()) {
            boolean isNewEmail = true;
            for (org.orcid.jaxb.model.v3.release.record.Email oldJsonEmail: oldEmailSet.getEmails()) {
                if (newJsonEmail.getValue().equals(oldJsonEmail.getEmail())){
                    isNewEmail = false;
                    // VISIBILITY UPDATE
                    if (!newJsonEmail.getVisibility().value().equals(oldJsonEmail.getVisibility().value())){
                        updateEmailVisibility(newJsonEmail);
                    }
                    // Primary email UPDATE
                    if (newJsonEmail.isPrimary() != null &&  newJsonEmail.isPrimary() && !oldJsonEmail.isPrimary()) {
                        org.orcid.pojo.ajaxForm.Email response  = setPrimary(request, newJsonEmail);
                        errors.addAll(response.getErrors());
                    }
                }
            }
            if (isNewEmail) {
                if (disposableEmailsService.isDisposableEmail(newJsonEmail.getValue())) {
                    errors.add("disposable_email");
                    continue;
                }
                // List emails to be added
                newEmails.add(newJsonEmail);
            }
        }
        
        for (org.orcid.jaxb.model.v3.release.record.Email oldJsonEmail : oldEmailSet.getEmails()) {
            boolean emailWasDeleted = true;
            for (org.orcid.pojo.ajaxForm.Email  newJsonEmail:   newEmailSet.getEmails()) {
                if (newJsonEmail.getValue().equals(oldJsonEmail.getEmail())){
                    emailWasDeleted = false;
                }
            }
            if (emailWasDeleted) {
                // List emails to be deleted
                deletedEmails.add(oldJsonEmail);
            }
        }
                      
        for (Email newEmail : newEmails) {
            AddEmail newEmailCasted = new org.orcid.pojo.AddEmail();
            newEmailCasted.setCurrent(true);
            newEmailCasted.setValue(newEmail.getValue());
            newEmailCasted.setVisibility(newEmail.getVisibility());
            newEmailCasted.setPrimary(false);
            newEmailCasted.setVerified(false);
            org.orcid.pojo.ajaxForm.Email response = addEmails(request, newEmailCasted);
            errors.addAll(response.getErrors());
            if (response.getErrors().isEmpty()) {
                emailListChange.getAddedEmails().add(response);
            }
            if (response.getErrors().isEmpty() && newEmail.isPrimary() != null &&  newEmail.isPrimary()) {
                org.orcid.pojo.ajaxForm.Email setAsPrimaryResponse = setPrimary(request, newEmail);
                errors.addAll(setAsPrimaryResponse.getErrors());
            }
            
        }
        
        for (org.orcid.jaxb.model.v3.release.record.Email deletedEmail : deletedEmails) {
            if (errors.isEmpty()) {
                Errors deleteResponse = deleteEmailJson(request, deletedEmail.getEmail());
                errors.addAll(deleteResponse.getErrors());
                if (deleteResponse.getErrors().isEmpty()) {
                    emailListChange.getRemovedEmails().add(deletedEmail);
                }
            }
        }

        // send security email
        if (Features.SEND_EMAIL_ON_EMAIL_LIST_CHANGE.isActive()) {
            if (!emailListChange.getAddedEmails().isEmpty() || !emailListChange.getRemovedEmails().isEmpty()) {
                recordEmailSender.sendEmailListChangeEmail(orcid, emailListChange);
            }
        }
        Emails updatedSet = emailManager.getEmails(getCurrentUserOrcid());
        List<ProfileEmailDomainEntity> updatedDomains = null;
        if (Features.EMAIL_DOMAINS.isActive()) {
            profileEmailDomainManager.updateEmailDomains(orcid, newEmailSet, updatedSet);
            updatedDomains = profileEmailDomainManagerReadOnly.getEmailDomains(getCurrentUserOrcid());
        }
        org.orcid.pojo.ajaxForm.Emails emailsResponse = org.orcid.pojo.ajaxForm.Emails.valueOf(updatedSet, updatedDomains);
        emailsResponse.setErrors(errors);
        return emailsResponse;
    }

    @RequestMapping(value = "/addEmail.json", method = RequestMethod.POST)
    public @ResponseBody org.orcid.pojo.ajaxForm.Email addEmails(HttpServletRequest request, @RequestBody org.orcid.pojo.AddEmail email) {
        List<String> errors = new ArrayList<String>();
        ProfileEntity profile = profileEntityCacheManager.retrieve(getCurrentUserOrcid());
        // Check password
        if (orcidSecurityManager.isPasswordConfirmationRequired()
                && (email.getPassword() == null || !encryptionManager.hashMatches(email.getPassword(), profile.getEncryptedPassword()))) {
            errors.add(getMessage("check_password_modal.incorrect_password"));
        }

        // if blank
        if (StringUtils.isBlank(email.getValue())) {
            errors.add(getMessage("Email.personalInfoForm.email"));
        }
        
        // if > 30
        Emails currentEmails = emailManager.getEmails(getCurrentUserOrcid());
        if(currentEmails.getEmails().size() > (EmailConstants.MAX_EMAIL_COUNT - 1 )) {
            errors.add(getMessage("Email.personalInfoForm.youCannotAddMore1") + " " + EmailConstants.MAX_EMAIL_COUNT + " "  + getMessage("Email.personalInfoForm.youCannotAddMore2"));
        }

        MapBindingResult mbr = new MapBindingResult(new HashMap<String, String>(), "Email");
        // Clean the email address so it doesn't contains any horizontal white spaces
        if (StringUtils.isNotBlank(email.getValue())) {
            email.setValue(OrcidStringUtils.filterEmailAddress(email.getValue()));
            if (PojoUtil.isEmpty(email.getValue())) {
                errors.add(getMessage("Email.personalInfoForm.email"));
            }
        }
        
        // make sure there are no dups
        validateEmailAddress(email.getValue(), false, false, request, mbr);

        for (ObjectError oe : mbr.getAllErrors()) {
            if (oe.getCode() != null) {
                errors.add(getMessage(oe.getCode(), oe.getArguments()));
            } else {
                errors.add(oe.getDefaultMessage());
            }
        }
        
        if (errors.isEmpty()) {
            // clear errors
            email.setErrors(new ArrayList<String>());
            String currentUserOrcid = getCurrentUserOrcid();            
            Map<String, String> keys = emailManager.addEmail(currentUserOrcid, email.toV3Email());
            if(!keys.isEmpty()) {
                request.getSession().setAttribute(EmailConstants.CHECK_EMAIL_VALIDATED, false);
            }
            String emailAddress = OrcidStringUtils.filterEmailAddress(email.getValue());
            // Store event
            profileHistoryEventManager.recordEmailUpdateEvent(currentUserOrcid, OrcidRequestUtil.getIpAddress(request), "Email " + emailAddress + " was added to " + currentUserOrcid);
            // Send email
            recordEmailSender.sendVerificationEmail(currentUserOrcid, emailAddress, email.isPrimary());
        } else {
            email.setErrors(errors);
        }
        return email;
    }
    
    @RequestMapping(value = "/validateEmail.json", method = RequestMethod.POST)
    public @ResponseBody org.orcid.pojo.ajaxForm.Email validatEmail(HttpServletRequest request, @RequestBody org.orcid.pojo.AddEmail email) {
        List<String> errors = new ArrayList<String>();

        MapBindingResult mbr = new MapBindingResult(new HashMap<String, String>(), "Email");
        // Clean the email address so it doesn't contains any horizontal white spaces
        if (StringUtils.isNotBlank(email.getValue())) {
            email.setValue(OrcidStringUtils.filterEmailAddress(email.getValue()));
        }
        if (StringUtils.isBlank(email.getValue())) {
            errors.add(getMessage("Email.personalInfoForm.email"));
        } else {
            validateEmailAddress(email.getValue(), false, false, request, mbr);
        }
        
        for (ObjectError oe : mbr.getAllErrors()) {
            if (oe.getCode() != null) {
                errors.add(getMessage(oe.getCode(), oe.getArguments()));
            } else {
                errors.add(oe.getDefaultMessage());
            }
        }
        if (!errors.isEmpty()) {
            email.setErrors(errors);
                          
        } 
        return email;

    }

    @RequestMapping(value = "/deleteEmail.json", method = RequestMethod.DELETE)
    public @ResponseBody Errors deleteEmailJson(HttpServletRequest request, @RequestParam("email") String email) {
        Errors errors = new Errors();
        if (PojoUtil.isEmpty(email)) {
            errors.getErrors().add(getMessage("Email.personalInfoForm.email"));
            return errors;
        }

        String currentUserOrcid = getCurrentUserOrcid();
        String owner = null;

        try {
            owner = emailManagerReadOnly.findOrcidIdByEmail(email);
        } catch (NoResultException nre) {

        }

        if (!currentUserOrcid.equals(owner)) {
            errors.getErrors().add(getMessage("Email.personalInfoForm.email"));
            return errors;
        }

        // Don't allow the user to delete a primary email
        if (emailManager.isPrimaryEmail(currentUserOrcid, email)) {
            errors.getErrors().add(getMessage("manage.email.primaryEmailDeletion"));
            return errors;
        } 
        
        if (emailManager.isUsersOnlyEmail(currentUserOrcid, email)) {
            errors.getErrors().add(getMessage("manage.email.primaryEmailDeletion"));
            return errors;
        } 
        
        boolean removed = emailManager.removeEmail(currentUserOrcid, email);
        if(removed) {
            // Store event
            profileHistoryEventManager.recordEmailUpdateEvent(currentUserOrcid, OrcidRequestUtil.getIpAddress(request), "Email " + email + " was removed from " + currentUserOrcid);
        }
        return errors;
    }
    
    @RequestMapping(value = "/email/visibility", method = RequestMethod.POST)
    public @ResponseBody org.orcid.pojo.ajaxForm.Email updateEmailVisibility(@RequestBody org.orcid.pojo.ajaxForm.Email email) {
        String orcid = getCurrentUserOrcid();
        String owner = emailManager.findOrcidIdByEmail(email.getValue());
        if(orcid.equals(owner)) {
            if(email.getVisibility() != null) {
                // Updates the visibility on the given email
                emailManager.updateVisibility(orcid, email.getValue(), email.getVisibility());
            }            
        }
        return email;
    }
    
    @RequestMapping(value = "/email/setPrimary", method = RequestMethod.POST)
    public @ResponseBody org.orcid.pojo.ajaxForm.Email setPrimary(HttpServletRequest request, @RequestBody org.orcid.pojo.ajaxForm.Email email) {
        String orcid = getCurrentUserOrcid();
        String owner = emailManager.findOrcidIdByEmail(email.getValue());
        if(orcid.equals(owner)) {
            // Sets the given email as primary
            Map<String, String> keys = emailManager.setPrimary(orcid, email.getValue().trim(), request);
            if(keys.containsKey("new")) {
                String newPrimary = keys.get("new");
                String oldPrimary = keys.get("old");
                if(keys.containsKey("sendVerification")) {
                    recordEmailSender.sendVerificationEmail(orcid, newPrimary, true);
                    request.getSession().setAttribute(EmailConstants.CHECK_EMAIL_VALIDATED, false);
                }
            }
        }
        return email;
    }
    
    @RequestMapping(value = "/email/edit.json", method = RequestMethod.GET)
    public @ResponseBody EditEmail getEmailEdit(HttpServletRequest request) {                                
        return new EditEmail();
    }
    
    @RequestMapping(value = "/email/edit", method = RequestMethod.POST)
    public @ResponseBody EditEmail editEmail(HttpServletRequest request, @RequestBody EditEmail editEmail) {
        String orcid = getCurrentUserOrcid();
        String owner = emailManager.findOrcidIdByEmail(editEmail.getOriginal());

        List<String> errors = new ArrayList<String>();
        if(!orcid.equals(owner)) {            
            errors.add(getMessage("Email.personalInfoForm.email"));
        }
        
        MapBindingResult mbr = new MapBindingResult(new HashMap<String, String>(), "Email");
        
        //Clean the edited email address so it doesn't contains any horizontal white spaces
        editEmail.setEdited(OrcidStringUtils.filterEmailAddress(editEmail.getEdited()));
                
        validateEmailAddress(editEmail.getEdited(), false, false, request, mbr);

        for (ObjectError oe : mbr.getAllErrors()) {
            if (oe.getCode() != null) {
                errors.add(getMessage(oe.getCode(), oe.getArguments()));
            } else {
                errors.add(oe.getDefaultMessage());
            }
        }
        
        if (errors.isEmpty()) {
            // clear errors
            editEmail.setErrors(new ArrayList<String>());
            String original = editEmail.getOriginal();
            String edited = editEmail.getEdited();
            Map<String, String> keys = emailManager.editEmail(orcid, original, edited, request);
            String verifyAddress = keys.get("verifyAddress");
            boolean isPrimaryEmail = keys.containsKey("new") ? true : false;
            recordEmailSender.sendVerificationEmail(orcid, verifyAddress, isPrimaryEmail);
        } else {
            editEmail.setErrors(errors);
        }
        return editEmail;
    }
    
    @RequestMapping(value = "/countryForm.json", method = RequestMethod.GET)
    public @ResponseBody AddressesForm getProfileCountryJson(HttpServletRequest request) {
        Addresses addresses = addressManager.getAddresses(getCurrentUserOrcid());
        AddressesForm form = AddressesForm.valueOf(addresses);
        // Set country name
        if (form != null && form.getAddresses() != null) {
            Map<String, String> countries = retrieveIsoCountries();
            for (AddressForm addressForm : form.getAddresses()) {
                addressForm.setCountryName(countries.get(addressForm.getIso2Country().getValue().name()));
            }
        }

        ProfileEntity profile = profileEntityCacheManager.retrieve(getCurrentUserOrcid());
        org.orcid.jaxb.model.v3.release.common.Visibility defaultVis = org.orcid.jaxb.model.v3.release.common.Visibility.valueOf(profile.getActivitiesVisibilityDefault());
        Visibility v = Visibility.valueOf(defaultVis);
        
        // Set the default visibility
        if (profile.getActivitiesVisibilityDefault() != null) {
            form.setVisibility(v);
        }

        return form;
    }

    @RequestMapping(value = "/countryForm.json", method = RequestMethod.POST)
    public @ResponseBody AddressesForm setProfileCountryJson(HttpServletRequest request, @RequestBody AddressesForm addressesForm) {
        addressesForm.setErrors(new ArrayList<String>());
        Map<String, String> countries = retrieveIsoCountries();
        if (addressesForm != null) {
            if (addressesForm.getAddresses() != null) {
                for (AddressForm form : addressesForm.getAddresses()) {
                    if (form.getIso2Country() == null || form.getIso2Country().getValue() == null) {
                        form.getErrors().add(getMessage("common.invalid_country"));
                    } else {
                        form.setCountryName(countries.get(form.getIso2Country().getValue().name()));
                    }
                    
                    //Validate visibility is not null
                    validateVisibility(form);
                    
                    copyErrors(form, addressesForm);
                    copyErrors(form.getVisibility(), addressesForm);
                }
            }

            if (!addressesForm.getErrors().isEmpty()) {
                return addressesForm;
            }

            Addresses addresses = addressesForm.toAddresses();
            AddressesForm af = AddressesForm.valueOf(addressManager.getAddresses(getCurrentUserOrcid()));
            Collections.reverse(af.getAddresses());
            if (!af.compare(addressesForm)) {
                addressManager.updateAddresses(getCurrentUserOrcid(), addresses);
            }
        }
        return addressesForm;
    }

    @RequestMapping(value = "/nameForm.json", method = RequestMethod.GET)
    public @ResponseBody NamesForm getNameForm() {
        String currentOrcid = getCurrentUserOrcid();
        Name name = recordNameManager.getRecordName(currentOrcid);
        return NamesForm.valueOf(name);
    }
    
    @RequestMapping(value = "/nameForm.json", method = RequestMethod.POST)
    public @ResponseBody NamesForm setNameFormJson(@RequestBody NamesForm nf) {
        nf.setErrors(new ArrayList<String>());

        // Strip any html code from names before validating them
        if (!PojoUtil.isEmpty(nf.getFamilyName())) {
            nf.getFamilyName().setValue(OrcidStringUtils.stripHtml(nf.getFamilyName().getValue()));
        }

        if (!PojoUtil.isEmpty(nf.getGivenNames())) {
            nf.getGivenNames().setValue(OrcidStringUtils.stripHtml(nf.getGivenNames().getValue()));
        }

        if (!PojoUtil.isEmpty(nf.getCreditName())) {
            nf.getCreditName().setValue(OrcidStringUtils.stripHtml(nf.getCreditName().getValue()));
        }

        //Validate visibility is not null
        validateVisibility(nf);
                
        if (nf.getGivenNames() == null)
            nf.setGivenNames(new Text());
        if (nf.getFamilyName() == null)
            nf.setFamilyName(new Text());
        if (nf.getCreditName() == null)
            nf.setCreditName(new Text());
        givenNameValidate(nf.getGivenNames());
        familyNameValidate(nf.getFamilyName());
        creditNameValidate(nf.getCreditName());
        copyErrors(nf.getGivenNames(), nf);
        copyErrors(nf.getFamilyName(), nf);
        copyErrors(nf.getCreditName(), nf);
        copyErrors(nf.getVisibility(), nf);
        if (nf.getErrors().size() > 0)
            return nf;
        Name name = nf.toName();

        String orcid = getCurrentUserOrcid();
        if (recordNameManager.exists(orcid)) {
            NamesForm names = NamesForm.valueOf(recordNameManager.getRecordName(orcid));
            if (!names.compare(nf)) {
                recordNameManager.updateRecordName(orcid, name);
            }
        } else {
            recordNameManager.createRecordName(orcid, name);
        }

        return nf;
    }

    @RequestMapping(value = "/biographyForm.json", method = RequestMethod.GET)
    public @ResponseBody BiographyForm getBiographyForm() {
        Biography bio = biographyManager.getBiography(getCurrentUserOrcid());
        BiographyForm form = BiographyForm.valueOf(bio);
        if(form.getVisibility() == null) {
            ProfileEntity profile = profileEntityCacheManager.retrieve(getCurrentUserOrcid()); 
            org.orcid.jaxb.model.v3.release.common.Visibility defaultVis = org.orcid.jaxb.model.v3.release.common.Visibility.valueOf(profile.getActivitiesVisibilityDefault());
            Visibility v = Visibility.valueOf(defaultVis);          
            form.setVisibility(v);
        }
        return form;
    }

    @RequestMapping(value = "/biographyForm.json", method = RequestMethod.POST)
    public @ResponseBody BiographyForm setBiographyFormJson(@RequestBody BiographyForm bf) {
        bf.setErrors(new ArrayList<String>());
        if (bf.getBiography() != null) {
            validateBiography(bf.getBiography());
            //Validate visibility is not null
            validateVisibility(bf);
            
            copyErrors(bf.getBiography(), bf);
            copyErrors(bf.getVisibility(), bf);
            if (bf.getErrors().size() > 0)
                return bf;

            Biography bio = new Biography();
            if (bf.getBiography() != null) {
                bio.setContent(bf.getBiography().getValue());
            }
            if (bf.getVisibility() != null && bf.getVisibility().getVisibility() != null) {
                org.orcid.jaxb.model.v3.release.common.Visibility v = org.orcid.jaxb.model.v3.release.common.Visibility.fromValue(bf.getVisibility().getVisibility().value());
                bio.setVisibility(v);
            }

            String orcid = getCurrentUserOrcid();

            if (StringUtils.isEmpty(bio.getContent())){
                if (biographyManager.exists(orcid)) {
                    biographyManager.deleteBiography(orcid);
                } else {
                    //do nothing - don't add empty bios
                }                  
            }else{
                if (biographyManager.exists(orcid)) {
                    BiographyForm biographyForm = BiographyForm.valueOf(biographyManager.getBiography(orcid));
                    if (!biographyForm.compare(bf)) {
                        biographyManager.updateBiography(orcid, bio);
                    }
                } else {
                    biographyManager.createBiography(orcid, bio);
                }                
            }

        }
        return bf;
    }

    /**
     * Authorize a delegate request done by an admin
     */
    @RequestMapping(value = { "/authorize-delegates" }, method = RequestMethod.GET)
    public ModelAndView authorizeDelegatesRequest(@RequestParam("key") String key) {
        try {
            Map<String, String> params = decryptDelegationKey(key);
            if (params.containsKey(AdminManager.MANAGED_USER_PARAM) && params.containsKey(AdminManager.TRUSTED_USER_PARAM)) {
                String managedOrcid = params.get(AdminManager.MANAGED_USER_PARAM);
                String trustedOrcid = params.get(AdminManager.TRUSTED_USER_PARAM);
                // Check if managed user is the same as the logged user
                if (managedOrcid.equals(getEffectiveUserOrcid())) {
                    // Check if the managed user email is verified, if not,
                    // verify it
                    verifyPrimaryEmailIfNeeded(managedOrcid);                    
                    givenPermissionToManager.create(getCurrentUserOrcid(), trustedOrcid);
                    return new ModelAndView("redirect:" + calculateRedirectUrl("/account?delegate=" + trustedOrcid));
                } else {
                    return new ModelAndView("redirect:" + calculateRedirectUrl("/account?wrongToken=true"));
                }
            } else {
                return new ModelAndView("redirect:" + calculateRedirectUrl("/account?invalidToken=true"));
            }
        } catch (UnsupportedEncodingException | EncryptionOperationNotPossibleException e) {
            return new ModelAndView("redirect:" + calculateRedirectUrl("/account?invalidToken=true"));
        }
    }
    
    @RequestMapping(value = { "/get-trusted-orgs.json" }, method = RequestMethod.GET)
    public @ResponseBody List<ApplicationSummary> getTrustedOrgs() {
        return profileEntityManager.getApplications(getCurrentUserOrcid());
    }

    /**
     * @throws UnsupportedEncodingException
     */
    @SuppressWarnings("unchecked")
    private Map<String, String> decryptDelegationKey(String encryptedKey) throws UnsupportedEncodingException {
        String jsonString = encryptionManager.decryptForExternalUse(new String(Base64.decodeBase64(encryptedKey), "UTF-8"));
        Map<String, String> params = (Map<String, String>) JsonUtils.readObjectFromJsonString(jsonString, Map.class);
        return params;
    }

    /**
     * Verify a primary email if it is not verified yet.
     * 
     * @param orcid
     *            The profile id to check
     */
    private void verifyPrimaryEmailIfNeeded(String orcid) {
        if (!emailManager.isPrimaryEmailVerified(orcid)) {
            try {
                emailManager.verifyPrimaryEmail(orcid);
            } catch(jakarta.persistence.NoResultException nre) {
                slackManager.sendSystemAlert(String.format("User with orcid %s have no primary email, so, we are setting the newest verified email, or, the newest email in case non is verified as the primary one", orcid));
            } catch(jakarta.persistence.NonUniqueResultException nure) {
                slackManager.sendSystemAlert(String.format("User with orcid %s have more than one primary email, so, we are setting the latest modified primary as the primary one", orcid));
            } 
        }
    }
    
    @RequestMapping(value = "/emailFrequencyOptions.json", method = RequestMethod.GET)
    public @ResponseBody EmailFrequencyOptions getEmailFrequencyOptions() {
        return emailManagerReadOnly.getEmailFrequencyOptions();
    }

    @RequestMapping(value = "/hasInterstitialFlag/{interstitialName}")
    public @ResponseBody Boolean hasInterstitialFlag(@PathVariable("interstitialName") String interstitialName) {
        String orcid = getCurrentUserOrcid();
        return profileInterstitialFlagManagerReadOnly.hasInterstitialFlag(orcid, interstitialName);
    }

    @RequestMapping(value = "/addInterstitialFlag", method = RequestMethod.POST)
    public @ResponseBody ProfileInterstitialFlagEntity addInterstitialFlag(@RequestBody String interstitialName) {
        String orcid = getCurrentUserOrcid();
        return profileInterstitialFlagManager.addInterstitialFlag(orcid, interstitialName);
    }

    @RequestMapping(value = "/getInterstitialFlags")
    public @ResponseBody List<String> getInterstitialFlags() {
        String orcid = getCurrentUserOrcid();
        return profileInterstitialFlagManagerReadOnly.findByOrcid(orcid);
    }
}
