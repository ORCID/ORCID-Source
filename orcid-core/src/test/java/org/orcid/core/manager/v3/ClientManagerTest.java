package org.orcid.core.manager.v3;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.annotation.Resource;
import jakarta.transaction.Transactional;

import org.apache.commons.lang.RandomStringUtils;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.orcid.core.BaseTest;
import org.orcid.core.constants.OrcidOauth2Constants;
import org.orcid.core.manager.EncryptionManager;
import org.orcid.core.manager.v3.read_only.ClientManagerReadOnly;
import org.orcid.jaxb.model.clientgroup.ClientType;
import org.orcid.jaxb.model.clientgroup.RedirectUriType;
import org.orcid.jaxb.model.message.ScopePathType;
import org.orcid.jaxb.model.v3.release.client.Client;
import org.orcid.jaxb.model.v3.release.client.ClientRedirectUri;
import org.orcid.persistence.dao.ClientDetailsDao;
import org.orcid.persistence.jpa.entities.ClientAuthorisedGrantTypeEntity;
import org.orcid.persistence.jpa.entities.ClientDetailsEntity;
import org.orcid.persistence.jpa.entities.ClientGrantedAuthorityEntity;
import org.orcid.persistence.jpa.entities.ClientRedirectUriEntity;
import org.orcid.persistence.jpa.entities.ClientRedirectUriStatus;
import org.orcid.persistence.jpa.entities.ClientResourceIdEntity;
import org.orcid.persistence.jpa.entities.ClientScopeEntity;
import org.orcid.persistence.jpa.entities.ClientSecretEntity;
import org.orcid.pojo.ajaxForm.PojoUtil;
import org.orcid.test.TargetProxyHelper;
import org.junit.experimental.categories.Category;
import org.orcid.test.DatabaseTest;

@Category(DatabaseTest.class)
public class ClientManagerTest extends BaseTest {
    private static final List<String> DATA_FILES = Arrays.asList("/data/SourceClientDetailsEntityData.xml");
    
    private static final String MEMBER_ID="5555-5555-5555-5558";
    
    @Resource(name = "clientManagerV3")
    private ClientManager clientManager;

    @Resource(name = "clientManagerReadOnlyV3")
    private ClientManagerReadOnly clientManagerReadOnly;
    
    @Resource
    private ClientDetailsDao clientDetailsDao;
    
    @Resource
    private EncryptionManager encryptionManager;
    
    @Mock
    private SourceManager sourceManager;
        
    @BeforeClass
    public static void initDBUnitData() throws Exception {
        initDBUnitData(DATA_FILES);
    }    
    
    @AfterClass
    public static void removeDBUnitData() throws Exception {
        List<String> reversedDataFiles = new ArrayList<String>(DATA_FILES);
        Collections.reverse(reversedDataFiles);
        removeDBUnitData(reversedDataFiles);
    }
    
    @Before
    public void before() {        
        MockitoAnnotations.initMocks(this);
        TargetProxyHelper.injectIntoProxy(clientManager, "sourceManager", sourceManager);
        when(sourceManager.retrieveActiveSourceId()).thenReturn(MEMBER_ID);        
    }
    
    @Test
    public void createClientTest() {
        String seed = RandomStringUtils.randomAlphanumeric(15);
        Client client = getClient(seed, MEMBER_ID);
        assertFalse(client.getId().startsWith("APP-"));
        client = clientManager.create(client);
        assertTrue(client.getId().startsWith("APP-"));
        ClientDetailsEntity newEntity = clientDetailsDao.find(client.getId());
        assertNotNull(newEntity);
        assertNotNull(newEntity.getDateCreated());
        assertNotNull(newEntity.getLastModified());
        assertEquals(client.getId(), newEntity.getId());
        assertEquals(MEMBER_ID, newEntity.getGroupProfileId());
                
        assertNotNull(newEntity.getAccessTokenValiditySeconds());
        assertTrue(newEntity.isAllowAutoDeprecate());        
        assertEquals("description " + seed, newEntity.getClientDescription());        
        assertEquals("client-name " + seed, newEntity.getClientName());
        assertEquals(ClientType.PREMIUM_CREATOR.name(), newEntity.getClientType());
        assertEquals("client-website " + seed, newEntity.getClientWebsite());        
        
        assertNotNull(newEntity.getClientRegisteredRedirectUris());   
        assertEquals(3, newEntity.getClientRegisteredRedirectUris().size());
        boolean found1 = false, found2 = false, found3 = false;
        for(ClientRedirectUriEntity rUri : newEntity.getClientRegisteredRedirectUris()) {
            assertNotNull(rUri.getRedirectUri());
            assertNotNull(rUri.getDateCreated());
            assertNotNull(rUri.getLastModified());            
            if(rUri.getRedirectUri().equals("redirect-uri-1 " + seed)) {
                assertEquals(ScopePathType.ACTIVITIES_READ_LIMITED.value(), rUri.getPredefinedClientScope());
                assertEquals("type-1 " + seed, rUri.getRedirectUriType());
                assertEquals("uri-act-type-1 " + seed, rUri.getUriActType());
                assertEquals("uri-geo-area-1 " + seed, rUri.getUriGeoArea());
                assertEquals(ClientRedirectUriStatus.OK, rUri.getStatus());
                found1 = true;
            } else if(rUri.getRedirectUri().equals("redirect-uri-2 " + seed)) {
                assertEquals(ScopePathType.ACTIVITIES_UPDATE.value(), rUri.getPredefinedClientScope());
                assertEquals("type-2 " + seed, rUri.getRedirectUriType());
                assertEquals("uri-act-type-2 " + seed, rUri.getUriActType());
                assertEquals("uri-geo-area-2 " + seed, rUri.getUriGeoArea());
                assertEquals(ClientRedirectUriStatus.OK, rUri.getStatus());
                found2 = true;
            } else if(rUri.getRedirectUri().equals("redirect-uri-3 " + seed)) {
                assertEquals(ScopePathType.AFFILIATIONS_CREATE.value(), rUri.getPredefinedClientScope());
                assertEquals("type-3 " + seed, rUri.getRedirectUriType());
                assertEquals("uri-act-type-3 " + seed, rUri.getUriActType());
                assertEquals("uri-geo-area-3 " + seed, rUri.getUriGeoArea());
                assertEquals(ClientRedirectUriStatus.RETIRED, rUri.getStatus());
                found3 = true;
            } else {
                fail("Invalid redirect uri: " + rUri.getRedirectUri());
            }
        }
        assertTrue(found1);
        assertTrue(found2);
        assertTrue(found3);
        validateClientConfigSettings(newEntity, null);
    }

    @Test
    public void editWithoutUpdatingConfigValues() {
        String seed = RandomStringUtils.randomAlphanumeric(15);
        Client originalClient = getClient(seed, MEMBER_ID);
        assertFalse(originalClient.getId().startsWith("APP-"));
        // Create the client
        Client client = clientManager.create(originalClient);
        String initialClientSecret = client.getDecryptedSecret();
        Map<String, List<Date>> configDates = configDates(clientDetailsDao.find(client.getId()));
        
        //Update some fields
        client.setAllowAutoDeprecate(false);
        client.setAuthenticationProviderId("updated-authentication-provider-id");
        client.setDescription("updated-desciption");
        client.setEmailAccessReason("updated-email-access-reason");
        client.setName("updated-client-name");
        client.setPersistentTokensEnabled(false);
        client.setWebsite("updated-website");        
        
        // Change group id, which should not be persisted
        client.setGroupProfileId("0000-0000-0000-0000");
        // Change client type, which should not be persisted
        client.setClientType(ClientType.UPDATER);
        
        // Add a new redirect uri
        ClientRedirectUri rUri = new ClientRedirectUri();
        Set<ScopePathType> scopes = new HashSet<ScopePathType>();
        scopes.add(ScopePathType.READ_LIMITED);
        scopes.add(ScopePathType.ACTIVITIES_UPDATE);
        rUri.setPredefinedClientScopes(scopes);
        rUri.setRedirectUri("new-redirect-uri");
        rUri.setRedirectUriType(RedirectUriType.IMPORT_WORKS_WIZARD.value());
        rUri.setUriActType("updated-uri-act-type");
        rUri.setUriGeoArea("updated-geo-area");
        rUri.setStatus("OK");
        client.getClientRedirectUris().add(rUri);
        
        //Edit the client
        clientManager.edit(client, false);
        
        //Verify new data is there
        ClientDetailsEntity entityClient = clientDetailsDao.find(client.getId());
        assertEquals(MEMBER_ID, entityClient.getGroupProfileId());        
        assertEquals("updated-desciption", entityClient.getClientDescription());        
        assertEquals("updated-client-name", entityClient.getClientName());
        assertEquals("updated-website", entityClient.getClientWebsite());
        assertEquals(initialClientSecret, encryptionManager.decryptForInternalUse(entityClient.getClientSecretForJpa()));
        assertFalse(entityClient.isAllowAutoDeprecate());
        
        //Verify authentication provider id doesn't changed
        assertNotEquals(originalClient.getAuthenticationProviderId(), client.getAuthenticationProviderId());
        assertEquals(originalClient.getAuthenticationProviderId(), entityClient.getAuthenticationProviderId());
        
        //Verify enable persistent tokens doesn't changed
        assertNotEquals(originalClient.isPersistentTokensEnabled(), client.isPersistentTokensEnabled());
        assertEquals(originalClient.isPersistentTokensEnabled(), entityClient.isPersistentTokensEnabled());
        
        //Verify config data doesn't changed
        validateClientConfigSettings(entityClient, null);
        assertEquals(configDates, configDates(entityClient));
    }
    
    @Test
    public void editUpdatingConfigValues() {
        String seed = RandomStringUtils.randomAlphanumeric(15);
        Client originalClient = getClient(seed, MEMBER_ID);
        assertFalse(originalClient.getId().startsWith("APP-"));
        // Create the client
        Client client = clientManager.create(originalClient);
        String initialClientSecret = client.getDecryptedSecret();
        Map<String, List<Date>> configDates = configDates(clientDetailsDao.find(client.getId()));
        
        //Update some fields
        client.setAllowAutoDeprecate(false);
        client.setAuthenticationProviderId("updated-authentication-provider-id");
        client.setDescription("updated-desciption");
        client.setEmailAccessReason("updated-email-access-reason");
        client.setName("updated-client-name");
        client.setPersistentTokensEnabled(false);
        client.setWebsite("updated-website");        
        
        // Change group id, which should not be persisted
        client.setGroupProfileId("0000-0000-0000-0000");
        // Change client type, which should not be persisted
        client.setClientType(ClientType.UPDATER);
        
        // Add a new redirect uri
        ClientRedirectUri rUri = new ClientRedirectUri();
        Set<ScopePathType> scopes = new HashSet<ScopePathType>();
        scopes.add(ScopePathType.READ_LIMITED);
        scopes.add(ScopePathType.ACTIVITIES_UPDATE);
        rUri.setPredefinedClientScopes(scopes);
        rUri.setRedirectUri("new-redirect-uri");
        rUri.setRedirectUriType(RedirectUriType.IMPORT_WORKS_WIZARD.value());
        rUri.setUriActType("updated-uri-act-type");
        rUri.setUriGeoArea("updated-geo-area");
        rUri.setStatus("OK");
        client.getClientRedirectUris().add(rUri);
        
        //Edit the client
        clientManager.edit(client, true);
        
        //Verify new data is there
        ClientDetailsEntity entityClient = clientDetailsDao.find(client.getId());
        assertEquals(MEMBER_ID, entityClient.getGroupProfileId());        
        assertEquals("updated-desciption", entityClient.getClientDescription());        
        assertEquals("updated-client-name", entityClient.getClientName());
        assertEquals("updated-website", entityClient.getClientWebsite());
        assertEquals(initialClientSecret, encryptionManager.decryptForInternalUse(entityClient.getClientSecretForJpa()));
        assertFalse(entityClient.isAllowAutoDeprecate());        
        
        //Verify authentication provider id changed
        assertNotEquals(originalClient.getAuthenticationProviderId(), client.getAuthenticationProviderId());
        assertEquals(client.getAuthenticationProviderId(), entityClient.getAuthenticationProviderId());        
        
        //Verify enable persistent tokens changed
        assertNotEquals(originalClient.isPersistentTokensEnabled(), client.isPersistentTokensEnabled());
        assertEquals(client.isPersistentTokensEnabled(), entityClient.isPersistentTokensEnabled());
        
        //Verify config data doesn't changed
        validateClientConfigSettings(entityClient, null);
        assertEquals(configDates, configDates(entityClient));
    }
    
    @Test
    public void editOboEnabled() {
        String seed = RandomStringUtils.randomAlphanumeric(15);
        Client originalClient = getClient(seed, MEMBER_ID);
        assertFalse(originalClient.getId().startsWith("APP-"));
        // Create the client
        Client client = clientManager.create(originalClient);
        client.setOboEnabled(true);
        
        clientManager.edit(client, true);
        
        ClientDetailsEntity entityClient = clientDetailsDao.find(client.getId());
        assertTrue(entityClient.getAuthorizedGrantTypes().contains(OrcidOauth2Constants.IETF_EXCHANGE_GRANT_TYPE)); 
    }
    
    @Test
    public void editOboDisabled() {
        String seed = RandomStringUtils.randomAlphanumeric(15);
        Client originalClient = getClient(seed, MEMBER_ID);
        assertFalse(originalClient.getId().startsWith("APP-"));
        // Create the client
        Client client = clientManager.create(originalClient);
        client.setOboEnabled(false);
        
        clientManager.edit(client, true);
        
        ClientDetailsEntity entityClient = clientDetailsDao.find(client.getId());
        assertFalse(entityClient.getAuthorizedGrantTypes().contains(OrcidOauth2Constants.IETF_EXCHANGE_GRANT_TYPE)); 
    }
            
    @Test(expected = IllegalArgumentException.class)
    public void editWithInvalidClientId() {
        Client client = new Client();
        client.setId("APP-0");
        clientManager.edit(client, false);
        fail();
    }

    @Test
    @Transactional
    public void editClientDontOverwriteConfigValuesTest() {
        // Create a new client
        String seed = RandomStringUtils.randomAlphanumeric(15);
        Client client = getClient(seed, MEMBER_ID);
        assertFalse(client.getId().startsWith("APP-"));
        client = clientManager.create(client);
        assertTrue(client.getId().startsWith("APP-"));
        assertEquals(ClientType.PREMIUM_CREATOR, client.getClientType());
        
        ClientDetailsEntity newEntity = clientDetailsDao.find(client.getId());
        assertEquals("authentication-provider-id " + seed, newEntity.getAuthenticationProviderId());
        assertNull(newEntity.getEmailAccessReason());
        newEntity.setAuthenticationProviderId("my-authentication-provider-id");
        newEntity.setEmailAccessReason("my-email-access-reason");
        newEntity.setPersistentTokensEnabled(true);
        newEntity.setAllowAutoDeprecate(true);
        clientDetailsDao.merge(newEntity);
        
        client.setName("Updated name");
        // Try to disable the persistent tokens
        client.setPersistentTokensEnabled(false);
        client.setAuthenticationProviderId("another-authentication-provider-id");
        client.setClientType(ClientType.PUBLIC_CLIENT);
        client.setDescription("Updated description");
        client.setEmailAccessReason("another-email-access-reason");
        client.setWebsite("http://updated.com");
        clientManager.edit(client, false);
        
        ClientDetailsEntity updatedEntity = clientDetailsDao.find(client.getId());
        // Check config options where not overwritten 
        assertEquals(client.getId(), updatedEntity.getId());
        assertEquals("my-authentication-provider-id", updatedEntity.getAuthenticationProviderId());
        assertEquals("my-email-access-reason", updatedEntity.getEmailAccessReason());
        assertTrue(updatedEntity.isPersistentTokensEnabled());
        assertEquals(ClientType.PREMIUM_CREATOR.name(), updatedEntity.getClientType());
        // Check updated fields where persisted
        assertEquals("Updated name", updatedEntity.getClientName());
        assertEquals("Updated description", updatedEntity.getClientDescription());
        assertEquals("http://updated.com", updatedEntity.getClientWebsite());
    }
    
    @Test
    public void resetClientSecret() {
        String clientId = "APP-5555555555555556";
        // Get an existing client
        Client client = clientManagerReadOnly.get(clientId);
        assertNotNull(client);
        assertNotNull(client.getDecryptedSecret());
        assertFalse(PojoUtil.isEmpty(client.getDecryptedSecret()));
        assertTrue(client.getDecryptedSecret().length() > 1);
        String secret1 = client.getDecryptedSecret();
        
        // Reset it one time
        clientManager.resetClientSecret(clientId);
        client = clientManagerReadOnly.get(clientId);
        assertFalse(PojoUtil.isEmpty(client.getDecryptedSecret()));
        assertTrue(client.getDecryptedSecret().length() > 1);
        assertNotEquals(secret1, client.getDecryptedSecret());
        String secret2 = client.getDecryptedSecret();
        
        // Reset it the second time
        clientManager.resetClientSecret(clientId);
        client = clientManagerReadOnly.get(clientId);
        assertFalse(PojoUtil.isEmpty(client.getDecryptedSecret()));
        assertTrue(client.getDecryptedSecret().length() > 1);
        assertNotEquals(secret1, client.getDecryptedSecret());
        assertNotEquals(secret2, client.getDecryptedSecret());  
        String secret3 = client.getDecryptedSecret();
        
        // Update the client and fetch secret again to confirm it doesn't changed
        client.setName("Updated name");
        clientManager.edit(client, false);
        client = clientManagerReadOnly.get(clientId);
        assertEquals("Updated name", client.getName());
        assertFalse(PojoUtil.isEmpty(client.getDecryptedSecret()));
        assertTrue(client.getDecryptedSecret().length() > 1);
        assertEquals(secret3, client.getDecryptedSecret());
    }

    @Test
    @Transactional
    public void saveClientWithConfigValuesTest() {
        // Create a new client
        String seed = RandomStringUtils.randomAlphanumeric(15);
        Client client = getClient(seed, MEMBER_ID);

        client.setAllowAutoDeprecate(false);
        client.setUserOBOEnabled(true);
        client.setOboEnabled(true);

        Client newClient = clientManager.createWithConfigValues(client);
        // Check config options where saved
        assertTrue(newClient.getId().startsWith("APP-"));
        assertEquals("authentication-provider-id " + seed, newClient.getAuthenticationProviderId());
        assertFalse(newClient.isAllowAutoDeprecate());
        assertTrue(newClient.isUserOBOEnabled());
        assertTrue(newClient.isOboEnabled());

        seed = RandomStringUtils.randomAlphanumeric(15);
        client = getClient(seed, MEMBER_ID);

        client.setAllowAutoDeprecate(true);
        client.setUserOBOEnabled(true);
        client.setOboEnabled(false);

        newClient = clientManager.createWithConfigValues(client);
        // Check config options where saved
        assertTrue(newClient.getId().startsWith("APP-"));
        assertEquals("authentication-provider-id " + seed, newClient.getAuthenticationProviderId());
        assertTrue(newClient.isAllowAutoDeprecate());
        assertTrue(newClient.isUserOBOEnabled());
        assertFalse(newClient.isOboEnabled());
    }

    @Test
    public void resetAndGetClientSecretTest() {
        String clientId = "APP-5555555555555556";
        // Get an existing client
        Client client = clientManagerReadOnly.get(clientId);
        assertNotNull(client);
        assertNotNull(client.getDecryptedSecret());
        assertFalse(PojoUtil.isEmpty(client.getDecryptedSecret()));
        assertTrue(client.getDecryptedSecret().length() > 1);
        String secret1 = client.getDecryptedSecret();

        // Reset it one time
        String newSecret = clientManager.resetAndGetClientSecret(clientId);
        assertFalse(PojoUtil.isEmpty(newSecret));
        assertNotEquals(secret1, newSecret);
        String secret2 = newSecret;

        // Reset it the second time
        newSecret = clientManager.resetAndGetClientSecret(clientId);
        assertFalse(PojoUtil.isEmpty(client.getDecryptedSecret()));
        assertNotEquals(secret1, newSecret);
        assertNotEquals(secret2, newSecret);
        String secret3 = newSecret;

        // Update the client and fetch secret again to confirm it didnt changed
        client.setName("Updated name");
        client = clientManager.edit(client, false);
        assertEquals("Updated name", client.getName());
        assertFalse(PojoUtil.isEmpty(client.getDecryptedSecret()));
        assertTrue(client.getDecryptedSecret().length() > 1);
        assertEquals(secret3, client.getDecryptedSecret());
    }

    private Map<String, List<Date>> configDates(ClientDetailsEntity entity) {
        Map<String, List<Date>> dates = new HashMap<>();
        for (ClientAuthorisedGrantTypeEntity grant : entity.getClientAuthorizedGrantTypes()) {
            dates.put("grant:" + grant.getGrantType(), Arrays.asList(grant.getDateCreated(), grant.getLastModified()));
        }
        for (ClientGrantedAuthorityEntity authority : entity.getClientGrantedAuthorities()) {
            dates.put("authority:" + authority.getAuthority(), Arrays.asList(authority.getDateCreated(), authority.getLastModified()));
        }
        for (ClientResourceIdEntity resource : entity.getClientResourceIds()) {
            dates.put("resource:" + resource.getResourceId(), Arrays.asList(resource.getDateCreated(), resource.getLastModified()));
        }
        for (ClientScopeEntity scope : entity.getClientScopes()) {
            dates.put("scope:" + scope.getScopeType(), Arrays.asList(scope.getDateCreated(), scope.getLastModified()));
        }
        for (ClientSecretEntity secret : entity.getClientSecrets()) {
            dates.put("secret:" + secret.getClientSecret(), Arrays.asList(secret.getDateCreated(), secret.getLastModified()));
        }
        return dates;
    }

    private void validateClientConfigSettings(ClientDetailsEntity entity, Date lastTimeEntityWasModified) {
        assertNotNull(entity.getAuthorizedGrantTypes());
        assertEquals(4, entity.getClientAuthorizedGrantTypes().size());
        boolean found1 = false, found2 = false, found3 = false, found4 = false;
        for(ClientAuthorisedGrantTypeEntity cagt : entity.getClientAuthorizedGrantTypes()) {
            assertNotNull(cagt.getDateCreated());
            assertTrue(lastTimeEntityWasModified == null ? true : lastTimeEntityWasModified.after(cagt.getDateCreated()));
            assertNotNull(cagt.getLastModified());
            assertTrue(lastTimeEntityWasModified == null ? true : lastTimeEntityWasModified.after(cagt.getLastModified()));
            if(cagt.getGrantType().equals("authorization_code")) {
                found1 = true;
            } else if(cagt.getGrantType().equals("client_credentials")) {
                found2 = true;
            } else if (cagt.getGrantType().equals("refresh_token")) {
                found3 = true;
            } else if(cagt.getGrantType().equals("implicit")) {
                found4 = true;
            } else {
                fail("Invalid authorized grant type: " + cagt.getGrantType());
            }
        }
        assertTrue(found1);
        assertTrue(found2);
        assertTrue(found3);
        assertTrue(found4);
        
        assertNotNull(entity.getClientGrantedAuthorities());        
        for(ClientGrantedAuthorityEntity cga : entity.getClientGrantedAuthorities()) {
            assertNotNull(cga.getDateCreated());
            assertTrue(lastTimeEntityWasModified == null ? true : lastTimeEntityWasModified.after(cga.getDateCreated()));
            assertNotNull(cga.getLastModified());
            assertTrue(lastTimeEntityWasModified == null ? true : lastTimeEntityWasModified.after(cga.getLastModified()));
            assertEquals("ROLE_CLIENT", cga.getAuthority());
        }        
        
        assertNotNull(entity.getClientResourceIds());
        assertEquals(1, entity.getClientResourceIds().size());
        for(ClientResourceIdEntity cri : entity.getClientResourceIds()) {
            assertNotNull(cri.getDateCreated());
            assertTrue(lastTimeEntityWasModified == null ? true : lastTimeEntityWasModified.after(cri.getLastModified()));
            assertNotNull(cri.getLastModified());
            assertTrue(lastTimeEntityWasModified == null ? true : lastTimeEntityWasModified.after(cri.getLastModified()));
            assertEquals("orcid", cri.getResourceId());
        }
        
        Set<String> scopes = ClientType.getScopes(ClientType.valueOf(entity.getClientType()));
        assertFalse(scopes.isEmpty());
        assertNotNull(entity.getClientScopes());
        for(ClientScopeEntity cs : entity.getClientScopes()) {
            assertNotNull(cs.getDateCreated());
            assertTrue(lastTimeEntityWasModified == null ? true : lastTimeEntityWasModified.after(cs.getLastModified()));
            assertNotNull(cs.getLastModified());
            assertTrue(lastTimeEntityWasModified == null ? true : lastTimeEntityWasModified.after(cs.getLastModified()));
            assertTrue(scopes.contains(cs.getScopeType()));
            // Remove it after finding it so we check there are no duplicates as well
            scopes.remove(cs.getScopeType());
        }
        assertTrue(scopes.isEmpty());
        
        assertNotNull(entity.getClientSecrets());
        assertEquals(1, entity.getClientSecrets().size());
        for(ClientSecretEntity cs : entity.getClientSecrets()) {
            assertNotNull(cs.getDateCreated());
            assertTrue(lastTimeEntityWasModified == null ? true : lastTimeEntityWasModified.after(cs.getLastModified()));
            assertNotNull(cs.getLastModified());
            assertTrue(lastTimeEntityWasModified == null ? true : lastTimeEntityWasModified.after(cs.getLastModified()));
            assertTrue(cs.isPrimary());
            assertFalse(PojoUtil.isEmpty(cs.getClientSecret()));
        }

    }
    
    private Client getClient(String randomString, String memberId) {
        Client client = new Client();
        client.setAllowAutoDeprecate(true);
        client.setAuthenticationProviderId("authentication-provider-id " + randomString);
        client.setClientType(ClientType.CREATOR);
        client.setDescription("description " + randomString);
        client.setEmailAccessReason("email-access-reason " + randomString);
        client.setGroupProfileId(memberId);
        client.setId(randomString);
        client.setName("client-name " + randomString);
        client.setPersistentTokensEnabled(true);
        client.setWebsite("client-website " + randomString);

        Set<ClientRedirectUri> clientRedirectUris = new HashSet<ClientRedirectUri>();
        ClientRedirectUri rUri1 = new ClientRedirectUri();
        Set<ScopePathType> scopes1 = new HashSet<ScopePathType>();
        scopes1.add(ScopePathType.ACTIVITIES_READ_LIMITED);
        rUri1.setPredefinedClientScopes(scopes1);
        rUri1.setRedirectUri("redirect-uri-1 " + randomString);
        rUri1.setRedirectUriType("type-1 " + randomString);
        rUri1.setUriActType("uri-act-type-1 " + randomString);
        rUri1.setUriGeoArea("uri-geo-area-1 " + randomString);
        rUri1.setStatus("OK");
        ClientRedirectUri rUri2 = new ClientRedirectUri();
        Set<ScopePathType> scopes2 = new HashSet<ScopePathType>();
        scopes2.add(ScopePathType.ACTIVITIES_UPDATE);
        rUri2.setPredefinedClientScopes(scopes2);
        rUri2.setRedirectUri("redirect-uri-2 " + randomString);
        rUri2.setRedirectUriType("type-2 " + randomString);
        rUri2.setUriActType("uri-act-type-2 " + randomString);
        rUri2.setUriGeoArea("uri-geo-area-2 " + randomString);
        rUri2.setStatus("OK");
        ClientRedirectUri rUri3 = new ClientRedirectUri();
        Set<ScopePathType> scopes3 = new HashSet<ScopePathType>();
        scopes3.add(ScopePathType.AFFILIATIONS_CREATE);
        rUri3.setPredefinedClientScopes(scopes3);
        rUri3.setRedirectUri("redirect-uri-3 " + randomString);
        rUri3.setRedirectUriType("type-3 " + randomString);
        rUri3.setUriActType("uri-act-type-3 " + randomString);
        rUri3.setUriGeoArea("uri-geo-area-3 " + randomString);
        rUri3.setStatus("RETIRED");
        clientRedirectUris.add(rUri1);
        clientRedirectUris.add(rUri2);
        clientRedirectUris.add(rUri3);
        client.setClientRedirectUris(clientRedirectUris);        
        return client;
    }
}
