package org.orcid.persistence.dao;

import org.orcid.persistence.jpa.entities.PasswordResetLinkEntity;

public interface PasswordResetLinkDao extends GenericDao<PasswordResetLinkEntity, String> {

    PasswordResetLinkEntity findForUpdate(String orcid);

    PasswordResetLinkEntity findLatest(String orcid);

    void saveLatest(String orcid, String tokenFingerprint);
}