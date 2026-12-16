package org.orcid.persistence.jpa.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "password_reset_link")
public class PasswordResetLinkEntity extends BaseEntity<String> {

    private static final long serialVersionUID = 1L;

    private String orcid;
    private String tokenFingerprint;
    private boolean used;

    @Override
    @Id
    @Column(name = "orcid", nullable = false, length = 19)
    public String getId() {
        return orcid;
    }

    public void setId(String orcid) {
        this.orcid = orcid;
    }

    @Column(name = "token_fingerprint", nullable = false, length = 64)
    public String getTokenFingerprint() {
        return tokenFingerprint;
    }

    public void setTokenFingerprint(String tokenFingerprint) {
        this.tokenFingerprint = tokenFingerprint;
    }

    @Column(name = "used", nullable = false)
    public boolean isUsed() {
        return used;
    }

    public void setUsed(boolean used) {
        this.used = used;
    }
}