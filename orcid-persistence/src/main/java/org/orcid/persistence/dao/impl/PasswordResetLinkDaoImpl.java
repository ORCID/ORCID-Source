package org.orcid.persistence.dao.impl;

import jakarta.persistence.LockModeType;
import jakarta.persistence.Query;

import org.orcid.persistence.dao.PasswordResetLinkDao;
import org.orcid.persistence.jpa.entities.PasswordResetLinkEntity;
import org.springframework.transaction.annotation.Transactional;

public class PasswordResetLinkDaoImpl extends GenericDaoImpl<PasswordResetLinkEntity, String> implements PasswordResetLinkDao {

    public PasswordResetLinkDaoImpl() {
        super(PasswordResetLinkEntity.class);
    }

    @Override
    @Transactional
    public PasswordResetLinkEntity findForUpdate(String orcid) {
        return entityManager.find(PasswordResetLinkEntity.class, orcid, LockModeType.PESSIMISTIC_WRITE);
    }

    @Override
    @Transactional
    public PasswordResetLinkEntity findLatest(String orcid) {
        return entityManager.find(PasswordResetLinkEntity.class, orcid);
    }

    @Override
    @Transactional
    public void saveLatest(String orcid, String tokenFingerprint) {
        entityManager.flush();

        Query query = entityManager.createNativeQuery("INSERT INTO password_reset_link "
                + "(orcid, token_fingerprint, used, date_created, last_modified) "
                + "VALUES (:orcid, :tokenFingerprint, false, now(), now()) "
                + "ON CONFLICT (orcid) DO UPDATE SET token_fingerprint = EXCLUDED.token_fingerprint, "
                + "used = false, last_modified = now()");
        query.setParameter("orcid", orcid);
        query.setParameter("tokenFingerprint", tokenFingerprint);
        query.executeUpdate();

        PasswordResetLinkEntity entity = entityManager.find(PasswordResetLinkEntity.class, orcid);
        if (entity != null) {
            entityManager.refresh(entity);
        }
    }
}