package org.orcid.frontend.web.controllers;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jakarta.annotation.Resource;
import jakarta.persistence.NoResultException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.core.MediaType;

import org.apache.commons.codec.binary.Base64;
import org.codehaus.jettison.json.JSONArray;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.orcid.core.constants.OrcidOauth2Constants;
import org.orcid.core.manager.*;
import org.orcid.core.manager.PasswordResetLinkManager.TokenStatus;
import org.orcid.core.manager.v3.ProfileEntityManager;
import org.orcid.core.manager.v3.ProfileHistoryEventManager;
import org.orcid.core.manager.v3.read_only.EmailManagerReadOnly;
import org.orcid.core.profile.history.ProfileHistoryEventType;
import org.orcid.core.togglz.Features;
import org.orcid.core.utils.OrcidRequestUtil;
import org.orcid.core.utils.PasswordResetToken;
import org.orcid.core.utils.cache.redis.RedisClient;
import org.orcid.frontend.email.RecordEmailSender;
import org.orcid.frontend.spring.session.redis.OrcidRedisIndexedSessionRepository;
import org.orcid.frontend.spring.ShibbolethAjaxAuthenticationSuccessHandler;
import org.orcid.frontend.spring.SocialAjaxAuthenticationSuccessHandler;
import org.orcid.frontend.spring.web.social.config.SocialSignInUtils;
import org.orcid.frontend.web.forms.OneTimeResetPasswordForm;
import org.orcid.frontend.web.util.CommonPasswords;
import org.orcid.core.utils.cache.redis.PasswordResetTokenEntry;
import org.orcid.jaxb.model.v3.release.record.Emails;
import org.orcid.persistence.jpa.entities.ProfileEntity;
import org.orcid.pojo.EmailRequest;
import org.orcid.pojo.ReactivationData;
import org.orcid.pojo.Redirect;
import org.orcid.pojo.ajaxForm.PojoUtil;
import org.orcid.pojo.ajaxForm.Reactivation;
import org.orcid.pojo.ajaxForm.Registration;
import org.orcid.pojo.ajaxForm.Text;
import org.orcid.utils.ExpiringLinkService;
import org.orcid.utils.OrcidStringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class PasswordResetController extends BaseController {

    private static final Logger LOGGER = LoggerFactory.getLogger(PasswordResetController.class);

    @Resource
    private RegistrationManager registrationManager;

    @Resource
    private EncryptionManager encryptionManager;

    @Resource
    private SocialAjaxAuthenticationSuccessHandler ajaxAuthenticationSuccessHandlerSocial;

    @Resource
    private TwoFactorAuthenticationManager twoFactorAuthenticationManager;

    @Resource
    private BackupCodeManager backupCodeManager;

    @Resource
    private ShibbolethAjaxAuthenticationSuccessHandler ajaxAuthenticationSuccessHandlerShibboleth;

    @Resource(name = "profileEntityManagerV3")
    private ProfileEntityManager profileEntityManager;

    @Resource
    private RegistrationController registrationController;

    @Resource
    private ProfileEntityCacheManager profileEntityCacheManager;

    @Resource(name = "emailManagerReadOnlyV3")
    private EmailManagerReadOnly emailManagerReadOnly;
    
    @Resource
    private SocialSignInUtils socialSignInUtils;
    
    @Resource
    private RecordEmailSender recordEmailSender;

    @Resource(name = "sessionRepository")
    private OrcidRedisIndexedSessionRepository sessionRepository;

    @Resource
    private ExpiringLinkService expiringLinkService;

    @Resource
    private RedisClient redisClient;

    @Resource
    private org.orcid.core.manager.PasswordResetLinkManager passwordResetLinkManager;

    private static final List<String> RESET_PASSWORD_PARAMS_WHITELIST = Arrays.asList("_");

    @RequestMapping(value = "/reset-password.json", method = RequestMethod.GET)
    public @ResponseBody EmailRequest getPasswordResetRequest() {
        return new EmailRequest();
    }

    @RequestMapping(value = "/validate-reset-password.json", method = RequestMethod.POST)
    public @ResponseBody EmailRequest validateResetPasswordRequest(@RequestBody EmailRequest passwordResetRequest) {
        List<String> errors = new ArrayList<>();
        passwordResetRequest.setErrors(errors);
        passwordResetRequest.setEmail(passwordResetRequest.getEmail().trim());
        if (!validateEmailAddress(passwordResetRequest.getEmail())) {
            errors.add(getMessage("Email.resetPasswordForm.invalidEmail"));
        }
        return passwordResetRequest;
    }
    
    @RequestMapping(value = "/forgot-id.json", method = RequestMethod.POST)
    public @ResponseBody EmailRequest issueForgottenIdRequest(@RequestBody EmailRequest forgotIdRequest) {
        List<String> errors = new ArrayList<>();
        forgotIdRequest.setErrors(errors);
        forgotIdRequest.setEmail(forgotIdRequest.getEmail().trim());
        if (!validateEmailAddress(forgotIdRequest.getEmail())) {
            errors.add(getMessage("Email.resetPasswordForm.invalidEmail"));
            return forgotIdRequest;
        }
        
        if (emailManager.emailExists(forgotIdRequest.getEmail())) {
            String orcid = emailManager.findOrcidIdByEmail(forgotIdRequest.getEmail());
            if (profileEntityManager.isDeactivated(orcid)) {
                recordEmailSender.sendReactivationEmail(forgotIdRequest.getEmail(), orcid);
            } else if (!profileEntityManager.isProfileClaimedByEmail(forgotIdRequest.getEmail())) {
                recordEmailSender.sendClaimReminderEmail(orcid,0,forgotIdRequest.getEmail());
            } else {
                recordEmailSender.sendForgottenIdEmail(forgotIdRequest.getEmail(), orcid);
            }
        } else {
            Locale locale = localeManager.getLocale();
            recordEmailSender.sendForgottenIdEmailNotFoundEmail(forgotIdRequest.getEmail(), locale);
        }
        forgotIdRequest.setSuccessMessage(getMessage("orcid.frontend.reset.password.successfulReset") + " " + forgotIdRequest.getEmail());
        return forgotIdRequest;
    }

    @RequestMapping(value = "/reset-password.json", method = RequestMethod.POST)
    public @ResponseBody ResponseEntity<EmailRequest> issuePasswordResetRequest(HttpServletRequest request, @RequestBody EmailRequest passwordResetRequest) {
        for (String param : request.getParameterMap().keySet()) {
            if (!RESET_PASSWORD_PARAMS_WHITELIST.contains(param)) {
                LOGGER.info("Password reset: Non whitelisted param '{}' for password reset request for email '{}'", param, passwordResetRequest.getEmail());
                // found parameter that has not been white-listed
                return new ResponseEntity<>(HttpStatus.UNPROCESSABLE_ENTITY);
            }
        }        
        LOGGER.info("Password reset: processing password reset request for '{}'", passwordResetRequest.getEmail());
        List<String> errors = new ArrayList<>();
        passwordResetRequest.setErrors(errors);
        passwordResetRequest.setEmail(passwordResetRequest.getEmail().trim());
        if (OrcidStringUtils.isValidOrcid(passwordResetRequest.getEmail())) {
            return issuePasswordResetRequestForOrcid(passwordResetRequest);
        }
        if (!validateEmailAddress(passwordResetRequest.getEmail())) {
            errors.add(getMessage("Email.resetPasswordForm.invalidEmail"));
            return new ResponseEntity<>(passwordResetRequest, HttpStatus.OK);
        }
        try {
            if (emailManager.emailExists(passwordResetRequest.getEmail())) {
                String orcid = emailManager.findOrcidIdByEmail(passwordResetRequest.getEmail());
                if (profileEntityManager.isDeactivated(orcid)) {
                    LOGGER.info("Password reset: Reactivation email sent to '{}'", passwordResetRequest.getEmail());
                    recordEmailSender.sendReactivationEmail(passwordResetRequest.getEmail(), orcid);
                } else if (!profileEntityManager.isProfileClaimedByEmail(passwordResetRequest.getEmail())) {
                    LOGGER.info("Password reset: API record creation email sent to '{}'", passwordResetRequest.getEmail());
                    recordEmailSender.sendClaimReminderEmail(orcid,0,passwordResetRequest.getEmail());
                } else {
                    // The sender fans the link out to every verified address on the record and
                    // logs the recipient counts itself, so this only records the request.
                    LOGGER.info("Password reset: Reset password requested for '{}'", passwordResetRequest.getEmail());
                    recordEmailSender.sendPasswordResetEmail(passwordResetRequest.getEmail(), orcid);
                }
            } else {
                Locale locale = localeManager.getLocale();
                LOGGER.info("Password reset: Email not found email sent to '{}' with locale '{}'", passwordResetRequest.getEmail(), locale);
                recordEmailSender.sendPasswordResetNotFoundEmail(passwordResetRequest.getEmail(), locale);
            }
            passwordResetRequest.setSuccessMessage(getMessage("orcid.frontend.reset.password.successfulReset") + " " + passwordResetRequest.getEmail());
            return new ResponseEntity<>(passwordResetRequest, HttpStatus.OK);
        } catch(Exception e) {
            LOGGER.error("Password reset: Unable to reset password for " + passwordResetRequest.getEmail(), e);                
            errors.add(getMessage("Email.resetPasswordForm.error"));
            return new ResponseEntity<>(passwordResetRequest, HttpStatus.BAD_REQUEST);
        }        
    }

    /**
     * A password reset requested with an ORCID iD, which only the mandatory
     * password reset notice on the sign in forms sends (PD-5692). The email
     * goes to the record's primary address, fanned out like any other reset.
     *
     * Only a record that has to reset its password gets one: an iD is public,
     * and every reset email replaces the record's previous reset link, so an
     * open iD path would let anyone invalidate anyone's link. The answer is the
     * same whatever happened, and it names only what the caller sent, never the
     * address the email went to.
     */
    private ResponseEntity<EmailRequest> issuePasswordResetRequestForOrcid(EmailRequest passwordResetRequest) {
        String orcid = passwordResetRequest.getEmail();
        try {
            if (Features.FORCE_PASSWORD_RESET.isActive() && profileEntityManager.isPasswordResetRequired(orcid)) {
                String primaryEmail = findPrimaryEmail(orcid);
                if (primaryEmail != null) {
                    LOGGER.info("Password reset: Reset password requested by ORCID iD for '{}'", orcid);
                    recordEmailSender.sendPasswordResetEmail(primaryEmail, orcid);
                } else {
                    LOGGER.warn("Password reset: No primary email to send the reset link to for '{}'", orcid);
                }
            } else {
                LOGGER.info("Password reset: ORCID iD request ignored for '{}', no mandatory password reset", orcid);
            }
            passwordResetRequest.setSuccessMessage(getMessage("orcid.frontend.reset.password.successfulReset") + " " + orcid);
            return new ResponseEntity<>(passwordResetRequest, HttpStatus.OK);
        } catch (Exception e) {
            LOGGER.error("Password reset: Unable to reset password for " + orcid, e);
            passwordResetRequest.getErrors().add(getMessage("Email.resetPasswordForm.error"));
            return new ResponseEntity<>(passwordResetRequest, HttpStatus.BAD_REQUEST);
        }
    }

    private String findPrimaryEmail(String orcid) {
        try {
            org.orcid.jaxb.model.v3.release.record.Email primary = emailManagerReadOnly.findPrimaryEmail(orcid);
            return primary == null || PojoUtil.isEmpty(primary.getEmail()) ? null : primary.getEmail();
        } catch (NoResultException e) {
            return null;
        }
    }

    /**
     * Whether the given password is the record's current one. Read from the
     * primary rather than the profile cache, so a password changed a moment ago
     * on another node is the one compared.
     */
    private boolean isCurrentPassword(String orcid, String password) {
        ProfileEntity profile = profileEntityManager.findByOrcid(orcid);
        return profile != null && profile.getEncryptedPassword() != null && password != null
                && encryptionManager.hashMatches(password, profile.getEncryptedPassword());
    }

    @RequestMapping(value = "/reset-password-email/{encryptedEmail}", method = RequestMethod.GET)
    public ModelAndView resetPasswordEmail(HttpServletRequest request, @PathVariable("encryptedEmail") String encryptedEmail) {
        ExpiringLinkService.VerificationResult verificationResult = expiringLinkService.verifyToken(encryptedEmail);
        if (verificationResult.getClaims() != null && isPasswordResetPurpose(verificationResult.getClaims())) {
            return resetPasswordPage();
        }
        try {
            PasswordResetToken passwordResetToken = buildResetTokenFromEncryptedLink(encryptedEmail);
            if (isTokenExpired(passwordResetToken)) {
                return new ModelAndView("redirect:" + calculateRedirectUrl("/reset-password?expired=true"));
            }
        } catch (EncryptionOperationNotPossibleException e) {
            // Let the Angular token resolver render the normal invalid-link panel.
        }
        return resetPasswordPage();
    }

    private ModelAndView resetPasswordPage() {
        ModelAndView result = new ModelAndView("password_one_time_reset");
        result.addObject("noIndex", true);
        return result;
    }

    @RequestMapping(value = "/reset-password-form-validate.json", method = RequestMethod.POST)
    public @ResponseBody OneTimeResetPasswordForm resetPasswordConfirmValidate(@RequestBody OneTimeResetPasswordForm resetPasswordForm) {
        
    	resetPasswordForm.setErrors(new ArrayList<String>());

    	Emails emails = null;
    	if (resetPasswordForm.getToken() != null) {
	    	PasswordResetToken passwordResetToken = buildResetTokenFromEncryptedLink(resetPasswordForm.getToken());
	    	String orcid = emailManagerReadOnly.findOrcidIdByEmail(passwordResetToken.getEmail());
	    	emails = emailManager.getEmails(orcid);
    	} 
    	passwordChecklistValidate(resetPasswordForm.getRetypedPassword(), resetPasswordForm.getNewPassword(), emails);
    	
        if (resetPasswordForm.getRetypedPassword() != null && !resetPasswordForm.getRetypedPassword().equals(resetPasswordForm.getNewPassword())) {
            setError(resetPasswordForm, "FieldMatch.registrationForm");
        }

        if (CommonPasswords.passwordIsCommon(resetPasswordForm.getNewPassword().getValue())) {
            setError(resetPasswordForm, "password.too_common", resetPasswordForm.getNewPassword());
        }
        return resetPasswordForm;
    }

    @RequestMapping(value = "/password-reset.json", method = RequestMethod.GET)
    public @ResponseBody OneTimeResetPasswordForm getResetPassword() {
    	
        OneTimeResetPasswordForm oneTimeResetPasswordForm  = new OneTimeResetPasswordForm();
        passwordChecklistValidate(oneTimeResetPasswordForm.getRetypedPassword(), oneTimeResetPasswordForm.getNewPassword());
        return oneTimeResetPasswordForm;
    }

    @RequestMapping(value = "/reset-password-email-v2.json", method = RequestMethod.POST)
    public @ResponseBody OneTimeResetPasswordForm submitPasswordResetV2(HttpServletRequest request, HttpServletResponse response,
            @RequestBody OneTimeResetPasswordForm oneTimeResetPasswordForm) {
        oneTimeResetPasswordForm.setErrors(new ArrayList<String>());

        String orcid = null;
        String token = oneTimeResetPasswordForm.getToken();
        ExpiringLinkService.VerificationResult verificationResult = expiringLinkService.verifyToken(token);
        
        if (verificationResult.getStatus() == ExpiringLinkService.VerificationStatus.VALID) {
            if (!isPasswordResetPurpose(verificationResult.getClaims())) {
                oneTimeResetPasswordForm.getErrors().add("invalidPasswordResetToken");
                return oneTimeResetPasswordForm;
            }
            orcid = verificationResult.getClaims().getSubject();
            String error = validateLatestResetTokenEntry(orcid, token, verificationResult.getClaims());
            if (error != null) {
                oneTimeResetPasswordForm.getErrors().add(error);
                return oneTimeResetPasswordForm;
            }
        } else if (verificationResult.getStatus() == ExpiringLinkService.VerificationStatus.EXPIRED) {
            if (verificationResult.getClaims() == null || isPasswordResetPurpose(verificationResult.getClaims())) {
                oneTimeResetPasswordForm.getErrors().add("expiredPasswordResetToken");
                oneTimeResetPasswordForm.setCanResend(canResend(token, verificationResult));
            } else {
                oneTimeResetPasswordForm.getErrors().add("invalidPasswordResetToken");
            }
            return oneTimeResetPasswordForm;
        } else {
            oneTimeResetPasswordForm.getErrors().add("invalidPasswordResetToken");
            return oneTimeResetPasswordForm;
        }

        passwordConfirmValidate(oneTimeResetPasswordForm.getRetypedPassword(), oneTimeResetPasswordForm.getNewPassword());

        Emails emails = emailManager.getEmails(orcid);
        oneTimeResetPasswordForm.setOrcid(orcid);

        passwordChecklistValidate(oneTimeResetPasswordForm.getRetypedPassword(), oneTimeResetPasswordForm.getNewPassword(), emails);
        if (!oneTimeResetPasswordForm.getNewPassword().getErrors().isEmpty() || !oneTimeResetPasswordForm.getRetypedPassword().getErrors().isEmpty()) {
            return oneTimeResetPasswordForm;
        }

        if (twoFactorAuthenticationManager.userUsing2FA(orcid)) {
            oneTimeResetPasswordForm.setTwoFactorEnabled(true);

            if (oneTimeResetPasswordForm.getTwoFactorCode() == null && oneTimeResetPasswordForm.getTwoFactorRecoveryCode() == null) {
                return oneTimeResetPasswordForm;
            } else {
                if (oneTimeResetPasswordForm.getTwoFactorRecoveryCode() != null && !oneTimeResetPasswordForm.getTwoFactorRecoveryCode().isEmpty()) {
                    if (!backupCodeManager.verify(orcid, oneTimeResetPasswordForm.getTwoFactorRecoveryCode())) {
                        oneTimeResetPasswordForm.setInvalidTwoFactorRecoveryCode(true);
                        return oneTimeResetPasswordForm;
                    }
                }
                else if (oneTimeResetPasswordForm.getTwoFactorCode() != null && !oneTimeResetPasswordForm.getTwoFactorCode().isEmpty()) {
                    if (!twoFactorAuthenticationManager.verificationCodeIsValid(oneTimeResetPasswordForm.getTwoFactorCode(), orcid)) {
                        oneTimeResetPasswordForm.setInvalidTwoFactorCode(true);
                        return oneTimeResetPasswordForm;
                    }
                }
                else {
                    oneTimeResetPasswordForm.setInvalidTwoFactorCode(true);
                    return oneTimeResetPasswordForm;
                }
            }
        }

        // Previous passwords cannot be reused (PD-5692). Checked only after 2FA
        // has passed, so the reset link alone cannot be used to test guesses
        // against the current password; the token is left unused for the retry
        if (isCurrentPassword(orcid, oneTimeResetPasswordForm.getNewPassword().getValue())) {
            oneTimeResetPasswordForm.getNewPassword().getErrors().add("Pattern.registrationForm.password.previouslyUsed");
            return oneTimeResetPasswordForm;
        }

        boolean versionedResetToken = isVersionedPasswordResetToken(verificationResult.getClaims());
        if (versionedResetToken) {
            final String resetOrcid = orcid;
            final String newPassword = oneTimeResetPasswordForm.getNewPassword().getValue();
            boolean consumed = passwordResetLinkManager.consumeLatestToken(resetOrcid, token,
                    () -> profileEntityManager.updatePassword(resetOrcid, newPassword));
            if (!consumed) {
                TokenStatus tokenStatus = passwordResetLinkManager.getTokenStatus(orcid, token);
                oneTimeResetPasswordForm.getErrors().add(tokenStatus == TokenStatus.USED ? "alreadyUsedPasswordResetToken" : "expiredPasswordResetToken");
                return oneTimeResetPasswordForm;
            }
        } else {
            profileEntityManager.updatePassword(orcid, oneTimeResetPasswordForm.getNewPassword().getValue());
        }
        sessionRepository.evictSessionsForOrcid(orcid);
        //send the security notification email on change password
        if(Features.SEND_EMAIL_ON_RESET_PASSWORD.isActive()) {
			recordEmailSender.sendOrcidSecurityResetPasswordEmail(orcid);
		}
        //reset the lock fields
        profileEntityManager.resetSigninLock(orcid);
        profileEntityCacheManager.remove(orcid);

        if (!versionedResetToken) {
            markResetTokenAsUsed(orcid, token, verificationResult);
        }

        String redirectUrl = calculateRedirectUrl(request, response, false);
        oneTimeResetPasswordForm.setSuccessRedirectLocation(redirectUrl);
        // Remove credentials before return
        oneTimeResetPasswordForm.setNewPassword(null);
        oneTimeResetPasswordForm.setRetypedPassword(null);
        return oneTimeResetPasswordForm;
    }
    
    @RequestMapping(value = "/reset-password-email-validate-token.json", method = RequestMethod.POST)
    public @ResponseBody OneTimeResetPasswordForm submitPasswordEmailValidatePassword(HttpServletRequest request, HttpServletResponse response,
            @RequestBody OneTimeResetPasswordForm oneTimeResetPasswordForm) {
        oneTimeResetPasswordForm.setErrors(new ArrayList<String>());

        String token = oneTimeResetPasswordForm.getToken();
        ExpiringLinkService.VerificationResult verificationResult = expiringLinkService.verifyToken(token);
        
        if (verificationResult.getStatus() == ExpiringLinkService.VerificationStatus.VALID) {
            if (!isPasswordResetPurpose(verificationResult.getClaims())) {
                oneTimeResetPasswordForm.getErrors().add("invalidPasswordResetToken");
                return oneTimeResetPasswordForm;
            }
            String orcid = verificationResult.getClaims().getSubject();
            String error = validateLatestResetTokenEntry(orcid, token, verificationResult.getClaims());
            if (error != null) {
                oneTimeResetPasswordForm.getErrors().add(error);
            }
            return oneTimeResetPasswordForm;
        } else if (verificationResult.getStatus() == ExpiringLinkService.VerificationStatus.EXPIRED) {
            if (verificationResult.getClaims() == null || isPasswordResetPurpose(verificationResult.getClaims())) {
                oneTimeResetPasswordForm.getErrors().add("expiredPasswordResetToken");
                oneTimeResetPasswordForm.setCanResend(canResend(token, verificationResult));
            } else {
                oneTimeResetPasswordForm.getErrors().add("invalidPasswordResetToken");
            }
            return oneTimeResetPasswordForm;
        } else {
            oneTimeResetPasswordForm.getErrors().add("invalidPasswordResetToken");
            return oneTimeResetPasswordForm;
        }
        
    }
    

    /**
     * Checks the submitted token against the single entry we keep in redis for the record.
     *
     * @return the error to report, or null when the token is the latest one and has not been used yet
     */
    @RequestMapping(value = "/reset-password-email-resend.json", method = RequestMethod.POST)
    public @ResponseBody Map<String, String> resendPasswordResetEmail(@RequestBody Map<String, String> request) {
        String token = request == null ? null : request.get("token");
        if (PojoUtil.isEmpty(token)) {
            return resendResponse("unavailable");
        }

        ExpiringLinkService.VerificationResult verificationResult;
        try {
            verificationResult = expiringLinkService.verifyToken(token);
        } catch (Exception e) {
            LOGGER.error("Password reset: unable to verify token for resend", e);
            return resendResponse("error");
        }
        if (verificationResult.getStatus() != ExpiringLinkService.VerificationStatus.EXPIRED || verificationResult.getClaims() == null
                || !isPasswordResetPurpose(verificationResult.getClaims()) || !isVersionedPasswordResetToken(verificationResult.getClaims())) {
            return resendResponse("unavailable");
        }

        String orcid = verificationResult.getClaims().getSubject();
        try {
            if (passwordResetLinkManager.getTokenStatus(orcid, token) != TokenStatus.ACTIVE) {
                return resendResponse("unavailable");
            }
            List<String> recipients = readPasswordResetRecipients(verificationResult.getClaims());
            if (recipients.isEmpty()) {
                return resendResponse("unavailable");
            }
            return resendResponse(recordEmailSender.resendPasswordResetEmail(orcid, token, recipients) ? "sent" : "unavailable");
        } catch (Exception e) {
            LOGGER.error("Password reset: unable to resend password reset link for '{}'", orcid, e);
            return resendResponse("error");
        }
    }

    private Map<String, String> resendResponse(String status) {
        return java.util.Collections.singletonMap("status", status);
    }

    private String validateLatestResetTokenEntry(String orcid, String token, com.nimbusds.jwt.JWTClaimsSet claims) {
        if (isVersionedPasswordResetToken(claims)) {
            try {
                TokenStatus status = passwordResetLinkManager.getTokenStatus(orcid, token);
                if (status == TokenStatus.ACTIVE) {
                    return null;
                }
                return status == TokenStatus.USED ? "alreadyUsedPasswordResetToken" : "expiredPasswordResetToken";
            } catch (Exception e) {
                LOGGER.error("Password reset: unable to validate durable reset-link state for '{}'", orcid, e);
                return "expiredPasswordResetToken";
            }
        }
        PasswordResetTokenEntry entry = PasswordResetTokenEntry.parse(redisClient.get(PasswordResetTokenEntry.redisKey(orcid)));
        if (entry == null || !token.equals(entry.getToken())) {
            // The link was superseded by a newer one, or the entry is already gone
            return "expiredPasswordResetToken";
        }
        if (entry.isUsed()) {
            return "alreadyUsedPasswordResetToken";
        }
        return null;
    }

    private boolean canResend(String token, ExpiringLinkService.VerificationResult verificationResult) {
        if (verificationResult.getStatus() != ExpiringLinkService.VerificationStatus.EXPIRED || verificationResult.getClaims() == null
                || !isPasswordResetPurpose(verificationResult.getClaims()) || !isVersionedPasswordResetToken(verificationResult.getClaims())) {
            return false;
        }
        String orcid = verificationResult.getClaims().getSubject();
        try {
            return passwordResetLinkManager.getTokenStatus(orcid, token) == TokenStatus.ACTIVE
                    && !readPasswordResetRecipients(verificationResult.getClaims()).isEmpty();
        } catch (Exception e) {
            LOGGER.error("Password reset: unable to determine resend eligibility for '{}'", orcid, e);
            return false;
        }
    }

    private boolean isPasswordResetPurpose(com.nimbusds.jwt.JWTClaimsSet claims) {
        return claims != null && ExpiringLinkService.ExpiringLinkType.PASSWORD_RESET.name().equals(claims.getClaim("type"));
    }

    private boolean isVersionedPasswordResetToken(com.nimbusds.jwt.JWTClaimsSet claims) {
        if (!isPasswordResetPurpose(claims)) {
            return false;
        }
        Object version = claims.getClaim(ExpiringLinkService.PASSWORD_RESET_VERSION_CLAIM);
        return version instanceof Number && ((Number) version).intValue() == ExpiringLinkService.PASSWORD_RESET_TOKEN_VERSION;
    }

    private List<String> readPasswordResetRecipients(com.nimbusds.jwt.JWTClaimsSet claims) {
        Object encryptedRecipients = claims.getClaim(ExpiringLinkService.PASSWORD_RESET_RECIPIENTS_CLAIM);
        if (!(encryptedRecipients instanceof String)) {
            return java.util.Collections.emptyList();
        }
        try {
            JSONArray recipients = new JSONArray(encryptionManager.decryptForExternalUse((String) encryptedRecipients));
            List<String> result = new ArrayList<String>();
            for (int i = 0; i < recipients.length(); i++) {
                String recipient = recipients.getString(i);
                if (!PojoUtil.isEmpty(recipient)) {
                    result.add(recipient);
                }
            }
            return result;
        } catch (Exception e) {
            LOGGER.warn("Password reset: could not read encrypted recipient snapshot", e);
            return java.util.Collections.emptyList();
        }
    }

    /**
     * Keeps the entry around until the token expires on its own, so a second click on the same link can be
     * told apart from an expired one.
     */
    private void markResetTokenAsUsed(String orcid, String token, ExpiringLinkService.VerificationResult verificationResult) {
        if (verificationResult.getStatus() != ExpiringLinkService.VerificationStatus.VALID) {
            // Legacy encrypted links have no redis entry
            return;
        }
        Date expiration = verificationResult.getClaims().getExpirationTime();
        long remainingSeconds = expiration == null ? 1 : (expiration.getTime() - System.currentTimeMillis()) / 1000;
        if (remainingSeconds < 1) {
            remainingSeconds = 1;
        }
        redisClient.set(PasswordResetTokenEntry.redisKey(orcid), new PasswordResetTokenEntry(token, true).serialize(), (int) remainingSeconds);
    }

    private PasswordResetToken buildResetTokenFromEncryptedLink(String encryptedLink) {
        try {
            
            String paramsString = encryptionManager.decryptForExternalUse(new String(Base64.decodeBase64(encryptedLink), "UTF-8"));
            return new PasswordResetToken(paramsString);
        } catch (UnsupportedEncodingException e) {
            LOGGER.error("Could not decrypt " + encryptedLink);
            throw new RuntimeException(getMessage("web.orcid.decrypt_passwordreset.exception"));
        }
    }

    private boolean isTokenExpired(PasswordResetToken passwordResetToken) {
        Date expiryDateOfOneHourFromIssueDate = org.apache.commons.lang.time.DateUtils.addHours(passwordResetToken.getIssueDate(), passwordResetToken.getDurationInHours());
        Date now = new Date();
        return (expiryDateOfOneHourFromIssueDate.getTime() < now.getTime());
    }

    @RequestMapping(value = "/sendReactivation.json", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON)
    public ResponseEntity<?> sendReactivation(@RequestParam(name="email", required=false) String email, @RequestParam(name="orcid", required=false) String orcid) throws UnsupportedEncodingException {

        if (email != null) {
            if (!email.contains("@")) {
                email = URLDecoder.decode(email, "UTF-8");
            }
    
            email = OrcidStringUtils.filterEmailAddress(email);
    
            if (!validateEmailAddress(email)) {
                String error = getMessage("Email.personalInfoForm.email");
                return ResponseEntity.ok("{\"sent\":false, \"error\":\"" + error + "\"}");
            } else {
                try{
                    orcid = emailManager.findOrcidIdByEmail(email);
                } catch(NoResultException nre) {
                    String error = getMessage("Email.resendClaim.invalidEmail");
                    return ResponseEntity.ok("{\"sent\":false, \"error\":\"" + error + "\"}");                
                }
            }
        } else {
            if (!OrcidStringUtils.isValidOrcid(orcid)) {
                String error = getMessage("Email.resetPasswordForm.error");
                return ResponseEntity.ok("{\"sent\":false, \"error\":\"" + error + "\"}");
            } else {
                try{
                    email = emailManager.findPrimaryEmail(orcid).getEmail();
                } catch(NoResultException nre) {
                    String error = getMessage("Email.resetPasswordForm.error");
                    return ResponseEntity.ok("{\"sent\":false, \"error\":\"" + error + "\"}");                
                }
            }
        }

        ProfileEntity entity = profileEntityCacheManager.retrieve(orcid);
        if (entity.getDeactivationDate() == null) {
            String error = getMessage("orcid.frontend.reactivate.error.already_active");
            return ResponseEntity.ok("{\"sent\":false, \"error\":\"" + error + "\"}");
        }

        recordEmailSender.sendReactivationEmail(email, orcid);
        return ResponseEntity.ok("{\"sent\":true}");
    }

    @RequestMapping(value = "/reactivation/{resetParams}", method = RequestMethod.GET)
    public ModelAndView reactivation(HttpServletRequest request, @PathVariable("resetParams") String resetParams, RedirectAttributes redirectAttributes) {
        ModelAndView mav = new ModelAndView("reactivation");
        mav.addObject("noIndex", true);
        return mav;
    }

    @RequestMapping(value = "/reactivationData.json", method = RequestMethod.GET)
    public @ResponseBody ReactivationData getResetPassword(@RequestParam(value = "params") String resetParams) {
        ReactivationData reactivationData = new ReactivationData();
        try {
            PasswordResetToken passwordResetToken = buildResetTokenFromEncryptedLink(resetParams);
            reactivationData.setReactivationLinkExpired(isTokenExpired(passwordResetToken));
            reactivationData.setEmail(passwordResetToken.getEmail());
            reactivationData.setTokenValid(true);
        } catch (EncryptionOperationNotPossibleException e) {
            reactivationData.setTokenValid(false);
            return reactivationData;
        }
        reactivationData.setResetParams(resetParams);
        return reactivationData;
    }

    @RequestMapping(value = { "/reactivationConfirm.json", "/shibboleth/reactivationConfirm.json" }, method = RequestMethod.POST)
    public @ResponseBody Redirect setReactivationConfirm(HttpServletRequest request, HttpServletResponse response, @RequestBody Reactivation reg)
            throws UnsupportedEncodingException {
        Redirect r = new Redirect();

        if (!registrationController.captchaConfirmationValid(request, reg)) {
            r.setUrl(getBaseUri() + "/register");
            setError(r, "registrationForm.recaptcha.error");
            return r;
        }

        // Strip any html code from names before validating them
        if (!PojoUtil.isEmpty(reg.getFamilyNames())) {
            reg.getFamilyNames().setValue(OrcidStringUtils.stripHtml(reg.getFamilyNames().getValue()));
        }

        if (!PojoUtil.isEmpty(reg.getGivenNames())) {
            reg.getGivenNames().setValue(OrcidStringUtils.stripHtml(reg.getGivenNames().getValue()));
        }

        // make sure validation still passes
        validateReactivationFields(request, reg);
        if (reg.getErrors() != null && reg.getErrors().size() > 0) {
            LOGGER.error("Multiple errors while reactivating an account: " + reg.getErrors().get(0));
            r.getErrors().add(reg.getErrors().get(0));
            return r;
        }

        if (reg.getValNumServer() == 0 || reg.getValNumClient() != reg.getValNumServer() / 2) {
            r.setUrl(getBaseUri() + "/register");
            return r;
        }

        reactivateAndLogUserIn(request, response, reg);
        registrationController.clearCaptchaSession(request);
        if(OrcidOauth2Constants.SOCIAL.equals(reg.getLinkType())) {
            Map<String, String> signedInData = socialSignInUtils.getSignedInData(request, response);
            if(signedInData != null && signedInData.containsKey(OrcidOauth2Constants.PROVIDER_ID)) {
                String providerId = signedInData.get(OrcidOauth2Constants.PROVIDER_ID);
                if(OrcidOauth2Constants.FACEBOOK.equals(providerId) || OrcidOauth2Constants.GOOGLE.equals(providerId)) {
                    ajaxAuthenticationSuccessHandlerSocial.linkSocialAccount(request, response);
                }
            }
        } else if (OrcidOauth2Constants.SHIBBOLETH.equals(reg.getLinkType())) {
            ajaxAuthenticationSuccessHandlerShibboleth.linkShibbolethAccount(request, response);
        }
        
        String redirectUrl = calculateRedirectUrl(request, response, false);
        r.setUrl(redirectUrl);
        return r;
    }

    public void validateReactivationFields(HttpServletRequest request, Registration reg) {
        reg.setErrors(new ArrayList<String>());

        activitiesVisibilityDefaultValidate(reg.getActivitiesVisibilityDefault());
        givenNameValidate(reg.getGivenNames());
        passwordValidate(reg.getPasswordConfirm(), reg.getPassword());
        passwordConfirmValidate(reg.getPasswordConfirm(), reg.getPassword());
        termsOfUserValidate(reg.getTermsOfUse());

        copyErrors(reg.getActivitiesVisibilityDefault(), reg);
        copyErrors(reg.getGivenNames(), reg);
        copyErrors(reg.getPassword(), reg);
        copyErrors(reg.getPasswordConfirm(), reg);
        copyErrors(reg.getTermsOfUse(), reg);

        // validate email addresses are available
        if (reg.getEmailsAdditional() != null && !reg.getEmailsAdditional().isEmpty()) {
            regEmailAdditionalValidate(request, reg);
        }
    }

    @RequestMapping(value = "/reactivateAdditionalEmailsValidate.json", method = RequestMethod.POST)
    public @ResponseBody Registration regEmailAdditionalValidate(HttpServletRequest request, @RequestBody Registration reg) {
        String orcid = emailManagerReadOnly.findOrcidIdByEmail(reg.getEmail().getValue());
        Iterator<Text> it = reg.getEmailsAdditional().iterator();
        while (it.hasNext()) {
            Text email = it.next();
            if (PojoUtil.isEmpty(email)) {
                it.remove();
            } else {
                additionalEmailValidateOnReactivate(request, reg, email, orcid);
                copyErrors(email, reg);
            }
        }
        return reg;
    }

    private void reactivateAndLogUserIn(HttpServletRequest request, HttpServletResponse response, Reactivation reactivation) {
        PasswordResetToken resetParams = buildResetTokenFromEncryptedLink(reactivation.getResetParams());
        String email = resetParams.getEmail();
        String orcid = emailManager.findOrcidIdByEmail(email);
        String password = reactivation.getPassword().getValue();

        // Reactivate the user
        // Return a list of email addresses that should be notified by this change
        List<String> emailsToNotify = profileEntityManager.reactivate(orcid, email, reactivation);

        // Notify any new email address
        if (!emailsToNotify.isEmpty()) {
            for (String emailToNotify : emailsToNotify) {
                boolean isPrimaryEmail = emailManager.isPrimaryEmail(orcid, emailToNotify);
                recordEmailSender.sendVerificationEmail(orcid, emailToNotify, isPrimaryEmail);
            }
        }

        // Clear the profile entity cache so the new password is loaded
        LOGGER.info("Clearing profile cache for orcid id: " + orcid);
        profileEntityCacheManager.remove(orcid);
        // Log user in
        registrationController.logUserIn(request, response, orcid, password);

        // Add the affiliation
        if (reactivation.getAffiliationForm() != null) {
            registrationManager.createAffiliation(reactivation, orcid);
        }
    }
}
