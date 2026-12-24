package org.orcid.core.manager.v3.impl;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;

import org.apache.commons.lang3.StringUtils;
import org.orcid.core.manager.v3.EmailManager;
import org.orcid.core.manager.v3.OrcidSecurityManager;
import org.orcid.core.manager.v3.ProfileEmailDomainManager;
import org.orcid.core.manager.v3.ProfileHistoryEventManager;
import org.orcid.core.manager.v3.SourceManager;
import org.orcid.core.manager.v3.read_only.impl.EmailManagerReadOnlyImpl;
import org.orcid.core.togglz.Features;
import org.orcid.core.utils.OrcidRequestUtil;
import org.orcid.jaxb.model.v3.release.common.Visibility;
import org.orcid.jaxb.model.v3.release.record.Email;
import org.orcid.persistence.aop.UpdateProfileLastModifiedAndIndexingStatus;
import org.orcid.persistence.dao.ProfileDao;
import org.orcid.persistence.jpa.entities.EmailEntity;
import org.orcid.persistence.jpa.entities.IndexingStatus;
import org.orcid.persistence.jpa.entities.ProfileEntity;
import org.orcid.persistence.jpa.entities.SourceEntity;
import org.orcid.pojo.ajaxForm.PojoUtil;
import org.orcid.utils.OrcidStringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 
 * @author Will Simpson
 * 
 */
public class EmailManagerImpl extends EmailManagerReadOnlyImpl implements EmailManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(EmailManagerImpl.class);
    
    @Resource(name = "sourceManagerV3")
    private SourceManager sourceManager;

    @Resource(name = "profileEmailDomainManager")
    private ProfileEmailDomainManager profileEmailDomainManager;

    @Resource
    private TransactionTemplate transactionTemplate;

    @Resource
    private ProfileDao profileDao;

    @Resource(name = "orcidSecurityManagerV3")
    protected OrcidSecurityManager orcidSecurityManager;

    @Resource(name = "profileHistoryEventManagerV3")
    private ProfileHistoryEventManager profileHistoryEventManager;
    
    @Override
    @Transactional
    @UpdateProfileLastModifiedAndIndexingStatus
    public boolean removeEmail(String orcid, String email) {
        if (isPrimaryEmail(orcid, email)) {
            throw new IllegalArgumentException("Can't mark primary email as deleted");
        }
        
        if (isUsersOnlyEmail(orcid, email)) {
            throw new IllegalArgumentException("Can't mark user's only email as deleted");
        }
        return emailDao.removeEmail(orcid, email);
    }

    @Override
    @Transactional
    @UpdateProfileLastModifiedAndIndexingStatus
    public boolean verifyEmail(String orcid, String email) {
        boolean result = emailDao.verifyEmail(email);
        if (result && Features.EMAIL_DOMAINS.isActive()) {
            profileEmailDomainManager.processDomain(orcid, email);
        }
        return result;
    }

    @Override
    @Transactional
    public boolean verifyPrimaryEmail(String orcid) {
        try {
            String primaryEmail = emailDao.findPrimaryEmail(orcid).getEmail();

            boolean result = emailDao.verifyEmail(primaryEmail);
            if (result && Features.EMAIL_DOMAINS.isActive()) {
                profileEmailDomainManager.processDomain(orcid, primaryEmail);
            }
            return result;
        } catch (jakarta.persistence.NoResultException nre) {
            String alternativePrimaryEmail = emailDao.findNewestVerifiedOrNewestEmail(orcid);
            emailDao.updatePrimary(orcid, alternativePrimaryEmail);
            String message = String.format("User with orcid %s have no primary email, so, we are setting the newest verified email, or, the newest email in case non is verified as the primary one", orcid);
            LOGGER.error(message);            
            throw nre;
        } catch (jakarta.persistence.NonUniqueResultException nure) {
            String alternativePrimaryEmail = emailDao.findNewestPrimaryEmail(orcid);
            emailDao.updatePrimary(orcid, alternativePrimaryEmail);            
            String message = String.format("User with orcid %s have more than one primary email, so, we are setting the latest modified primary as the primary one", orcid);
            LOGGER.error(message);                         
            throw nure;
        }               
    }

    @Override
    @Transactional
    public boolean moveEmailToOtherAccount(String email, String origin, String destination) {
        boolean moved = emailDao.moveEmailToOtherAccountAsNonPrimary(email, origin, destination);
        if (moved) {
            profileDao.updateLastModifiedDateAndIndexingStatusWithoutResult(destination, new Date(), IndexingStatus.PENDING);
        }
        return moved;
    }

    @Override
    @Transactional
    public boolean verifySetCurrentAndPrimary(String orcid, String email) {
        if (PojoUtil.isEmpty(orcid) || PojoUtil.isEmpty(email)) {
            throw new IllegalArgumentException("orcid or email param is empty or null");
        }

        boolean result = emailDao.updateVerifySetCurrentAndPrimary(orcid, email);
        if (result && Features.EMAIL_DOMAINS.isActive()) {
            profileEmailDomainManager.processDomain(orcid, email);
        }
        return result;
    }

    /***
     * Indicates if the given email address could be auto deprecated given the
     * ORCID rules. See
     * https://trello.com/c/ouHyr0mp/3144-implement-new-auto-deprecate-workflow-
     * for-members-unclaimed-ids
     * 
     * @param email
     *            Email address
     * @return true if the email exists in a non claimed record and the client
     *         source of the record allows auto deprecating records
     */
    @Override
    public boolean isAutoDeprecateEnableForEmail(String email) {
        if (PojoUtil.isEmpty(email)) {
            return false;
        }
        Map<String, String> emailKeys = getEmailKeys(email);
        return emailDao.isAutoDeprecateEnableForEmailUsingHash(emailKeys.get(HASH));        
    }
    
    /**
     * TODO: Returns true when the primary email is verified, this because the
     * email sender is on the orcid-web project until we finish migrating the
     * jersey libs, so, the calling function should know that the primary email
     * have changed; for now it returns the new and old primary email
     */    
    @Override
    @Transactional
    public Map<String, String> addEmail(String orcid, Email email) {        
        Map<String, String> keys = new HashMap<String, String>();
        SourceEntity sourceEntity = sourceManager.retrieveActiveSourceEntity();
        String sourceId = sourceEntity.getSourceProfile() == null ? null : sourceEntity.getSourceProfile().getId();
        String clientSourceId = sourceEntity.getSourceClient() == null ? null : sourceEntity.getSourceClient().getId();        
        Map<String, String> emailKeys = getEmailKeys(email.getEmail());
        OrcidStringUtils.validateEmailLength(emailKeys.get(FILTERED_EMAIL));
        
        Email currentPrimaryEmail = null;
        try {
            currentPrimaryEmail = findPrimaryEmail(orcid);
        } catch(Exception e) {
            LOGGER.error(String.format("User with orcid %s doesnt have a primary email address", orcid));
        }
        
        // Create the new email
        emailDao.addEmail(orcid, emailKeys.get(FILTERED_EMAIL), emailKeys.get(HASH), email.getVisibility().name(), sourceId, clientSourceId);
        if (email.isPrimary()) {
            // if primary email changed send notification.
            if (!StringUtils.equals(currentPrimaryEmail.getEmail(), emailKeys.get(FILTERED_EMAIL))) {                
                keys.put("new", emailKeys.get(FILTERED_EMAIL));
                keys.put("old", currentPrimaryEmail.getEmail());                
            }
        }
        return keys;
    }
    
    @Override
    public boolean hideAllEmails(String orcid) {
        return emailDao.hideAllEmails(orcid);
    }

    @Override
    public boolean updateVisibility(String orcid, String email, Visibility visibility) {
        return emailDao.updateVisibility(orcid, email, visibility.name());
    }
    
    /**
     * TODO: Returns a map with the new primary email and the old primary email
     * when the primary email is updated, this because the email sender is on
     * the orcid-web project until we finish migrating the jersey libs, so, the
     * calling function should know that the primary email have changed
     */
    @Override
    @Transactional
    public Map<String, String> setPrimary(String orcid, String email, HttpServletRequest request) {
        Map<String, String> keys = new HashMap<String, String>();
        Email currentPrimaryEmail = this.findPrimaryEmail(orcid);
        EmailEntity newPrimary = emailDao.findByEmail(email); 
        if(newPrimary != null && !currentPrimaryEmail.getEmail().equals(email)) {
            emailDao.updatePrimary(orcid, email);
            keys.put("new", email);
            keys.put("old", currentPrimaryEmail.getEmail());
            profileHistoryEventManager.recordEmailUpdateEvent(orcid, getRequestIpAddress(request),
                    "Primary email changed from " + currentPrimaryEmail.getEmail() + " to " + email);
            
            if (!newPrimary.getVerified()) {
                keys.put("sendVerification", "true");                
            }
        }
        return keys;
    }
    
    /**
     * TODO: Returns true when the primary email is verified, this because the
     * email sender is on the orcid-web project until we finish migrating the
     * jersey libs, so, the calling function should know that the primary email
     * have changed
     */    
    @Override
    @Transactional
    public Map<String, String> editEmail(String orcid, String original, String edited, HttpServletRequest request) {
        Map<String, String> keys = new HashMap<String, String>();
        EmailEntity originalEntity = emailDao.findByEmail(original); 
        Map<String, String> emailKeys = getEmailKeys(edited);        
        OrcidStringUtils.validateEmailLength(emailKeys.get(FILTERED_EMAIL));
        EmailEntity updatedEntity = new EmailEntity();
        updatedEntity.setSourceId(orcid);
        updatedEntity.setEmail(emailKeys.get(FILTERED_EMAIL));
        updatedEntity.setId(emailKeys.get(HASH));
        updatedEntity.setVerified(Boolean.FALSE);
        updatedEntity.setCurrent(originalEntity.getCurrent());
        updatedEntity.setVisibility(originalEntity.getVisibility());
        updatedEntity.setPrimary(originalEntity.getPrimary());
        updatedEntity.setOrcid(originalEntity.getOrcid());

        if (originalEntity.getPrimary()) {
            // if primary email changed send notification.
            if (!StringUtils.equals(original, emailKeys.get(FILTERED_EMAIL))) {
                keys.put("new", emailKeys.get(FILTERED_EMAIL));
                keys.put("old", original);                
            }
        }
        
        emailDao.persist(updatedEntity);
        emailDao.remove(originalEntity.getId());
        if (!StringUtils.equals(original, emailKeys.get(FILTERED_EMAIL))) {
            profileHistoryEventManager.recordEmailUpdateEvent(orcid, getRequestIpAddress(request),
                    "Email changed from " + original + " to " + emailKeys.get(FILTERED_EMAIL));
        }
        keys.put("verifyAddress", emailKeys.get(FILTERED_EMAIL));
        return keys;
    }

    @Override
    @Transactional
    public void reactivatePrimaryEmail(String orcid, String email) {
        Map<String, String> emailKeys = getEmailKeys(email);       
        String hash = emailKeys.get(HASH);
        EmailEntity entity = emailDao.find(hash);
        if(!orcid.equals(entity.getOrcid())) {
            throw new IllegalArgumentException("Email with hash {}" + hash + " doesn't belong to " + orcid);
        }
        if(!PojoUtil.isEmpty(entity.getEmail()) && !email.equalsIgnoreCase(entity.getEmail())) {            
            throw new IllegalArgumentException("Email address with hash " + hash + " is already populated and doesn't match the given address " + email);            
        }
        // Update the email just in case the email is empty
        if(PojoUtil.isEmpty(entity.getEmail())) {
            entity.setEmail(emailKeys.get(FILTERED_EMAIL));
        }
        entity.setPrimary(true);
        entity.setVerified(true);
        if (entity.getDateVerified() == null) {
            entity.setDateVerified(new Date());
        }
        emailDao.merge(entity);
    }

    @Override
    public Integer clearEmailsAfterReactivation(String orcid) {
        if(PojoUtil.isEmpty(orcid)) {
           return 0; 
        }
        return emailDao.clearEmailsAfterReactivation(orcid);
    }

    @Override
    public boolean reactivateOrCreate(String orcid, String email, Visibility visibility) {
        Map<String, String> emailKeys = getEmailKeys(email);
        EmailEntity entity = emailDao.find(emailKeys.get(HASH));
        // If email doesn't exists, create it
        if(entity == null) {
            OrcidStringUtils.validateEmailLength(emailKeys.get(FILTERED_EMAIL));
            emailDao.addEmail(orcid, emailKeys.get(FILTERED_EMAIL), emailKeys.get(HASH), visibility.name(), orcid, null);
            return true;
        } else {
            if(orcid.equals(entity.getOrcid())) {
                entity.setEmail(emailKeys.get(FILTERED_EMAIL));
                entity.setPrimary(false);
                entity.setVerified(false);
                entity.setVisibility(visibility.name());
                emailDao.merge(entity);  
                if(!entity.getVerified()) {
                    return true;
                }
            } else {
                throw new IllegalArgumentException("Email " + emailKeys.get(FILTERED_EMAIL) + " belongs to other record than " + orcid);
            }
        }
        
        return false;
    }

    @Override
    public void removeUnclaimedEmail(String orcid, String emailAddress) {
        ProfileEntity entity = profileDao.find(orcid);
        if (entity.getClaimed() != null && entity.getClaimed()) {
            throw new IllegalArgumentException("Profile is claimed");
        }
        emailDao.removeEmail(orcid, emailAddress);
    }

    @Override
    @Transactional
    public List<Email> removeEmails(String adminId, String orcid, List<String> emailsToRemove) {
        if (!orcidSecurityManager.isAdmin()) {
            throw new AccessDeniedException("Admin privileges required to remove emails");
        }

        List<EmailEntity> currentEmails = emailDao.findByOrcid(orcid, System.currentTimeMillis());

        if (emailsToRemove.size() >= currentEmails.size()) {
            throw new IllegalArgumentException("Can't mark all user's as deleted");
        }

        List<EmailEntity> remainingEmails = transactionTemplate.execute(status -> {
            emailsToRemove.forEach(email -> emailDao.removeEmail(orcid, email));
            String comment = "Admin " + adminId + " removed emails: " + emailsToRemove + " from user " + orcid;
            profileHistoryEventManager.recordAdminEmailUpdateEvent(orcid, OrcidRequestUtil.getIpAddress(OrcidRequestUtil.getCurrentRequest()), comment);
            List<EmailEntity> remaining = emailDao.findByOrcid(orcid, System.currentTimeMillis());
            ensurePrimaryEmail(orcid, remaining);
            return remaining;
        });

        List<Email> result = toEmailList(remainingEmails);
        org.orcid.jaxb.model.v3.release.record.Emails emails = new org.orcid.jaxb.model.v3.release.record.Emails();
        emails.setEmails(result);
        profileEmailDomainManager.updateEmailDomains(orcid, null, emails);

        return result;
    }

    private void ensurePrimaryEmail(String orcid, List<EmailEntity> emails) {
        boolean hasPrimaryEmail = emails.stream()
                .anyMatch(email -> Boolean.TRUE.equals(email.getPrimary()));

        if (!hasPrimaryEmail && !emails.isEmpty()) {
            String newPrimaryEmail = emails.get(0).getEmail();
            emailDao.updatePrimary(orcid, newPrimaryEmail);
            emails.get(0).setPrimary(Boolean.TRUE);
        }
    }

    private List<Email> toEmailList(List<EmailEntity> entities) {
        return jpaJaxbEmailAdapter.toEmailList(entities);
    }

    private String getRequestIpAddress(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        return OrcidRequestUtil.getIpAddress(request);
    }
}
