package org.orcid.core.manager.impl;

import static org.junit.Assert.assertEquals;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.jasypt.encryption.pbe.PooledPBEStringEncryptor;
import org.jasypt.exceptions.EncryptionOperationNotPossibleException;
import org.junit.Test;

public class EncryptionManagerImplTest {

    @Test
    public void decryptForExternalUseSupportsCurrentEncryptionKey() {
        String plaintext = "[\"original@example.org\"]";
        String encryptedWithCurrentKey = encryptor("PBEWITHSHA256AND128BITAES-CBC-BC", "current-key").encrypt(plaintext);

        EncryptionManagerImpl encryptionManager = new EncryptionManagerImpl();
        initialize(encryptionManager);

        assertEquals(plaintext, encryptionManager.decryptForExternalUse(encryptedWithCurrentKey));
    }

    @Test
    public void decryptForExternalUseSupportsLegacyAlgorithmWithCurrentKey() {
        String plaintext = "[\"original@example.org\"]";
        String encryptedWithLegacyAlgorithm = encryptor("PBEWithMD5AndDES", "current-key").encrypt(plaintext);

        EncryptionManagerImpl encryptionManager = new EncryptionManagerImpl();
        initialize(encryptionManager);

        assertEquals(plaintext, encryptionManager.decryptForExternalUse(encryptedWithLegacyAlgorithm));
    }

    @Test(expected = EncryptionOperationNotPossibleException.class)
    public void decryptForExternalUseRejectsPreviousEncryptionKey() {
        String encryptedWithPreviousKey = encryptor("PBEWITHSHA256AND128BITAES-CBC-BC", "previous-key").encrypt("recipient");

        EncryptionManagerImpl encryptionManager = new EncryptionManagerImpl();
        initialize(encryptionManager);

        encryptionManager.decryptForExternalUse(encryptedWithPreviousKey);
    }

    private void initialize(EncryptionManagerImpl encryptionManager) {
        encryptionManager.setPassPhraseForInternalEncryption("internal-key");
        encryptionManager.setIterationCountForInternalEncryption(19);
        encryptionManager.setExternalEncryptor(encryptor("PBEWITHSHA256AND128BITAES-CBC-BC", "current-key"));
        encryptionManager.setLegacyExternalEncryptor(encryptor("PBEWithMD5AndDES", "current-key"));
        encryptionManager.afterPropertiesSet();
    }

    private PooledPBEStringEncryptor encryptor(String algorithm, String passPhrase) {
        PooledPBEStringEncryptor encryptor = new PooledPBEStringEncryptor();
        encryptor.setAlgorithm(algorithm);
        encryptor.setProvider(new BouncyCastleProvider());
        encryptor.setPassword(passPhrase);
        encryptor.setKeyObtentionIterations(19);
        encryptor.setPoolSize(4);
        encryptor.initialize();
        return encryptor;
    }
}