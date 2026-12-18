package org.orcid.listener.s3;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Date;

import jakarta.ws.rs.core.MediaType;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

public class S3MessagingServiceTest {

    @Mock
    private S3Client s3;

    @Before
    public void before() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void uploadsPreserveBucketKeyContentTypeAndLength() {
        byte[] content = new byte[] { 1, 2, 3, 4 };
        S3MessagingService service = createService();

        service.sendV2Item("v2-record", content, MediaType.APPLICATION_XML, new Date(), false);
        service.sendV2Item("v2-activity", content, MediaType.APPLICATION_XML, new Date(), true);
        service.sendV3Item("0000-0000-0000-0004", "v3-activity", content, MediaType.APPLICATION_XML, new Date(), true);
        service.sendV3Item("0000-0000-0000-0004", "v3-record", content, MediaType.APPLICATION_XML, new Date(), false);

        ArgumentCaptor<PutObjectRequest> requests = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3, times(4)).putObject(requests.capture(), any(RequestBody.class));
        assertPutRequest(requests.getAllValues().get(0), "v2-summaries", "v2-record", content.length);
        assertPutRequest(requests.getAllValues().get(1), "v2-activities", "v2-activity", content.length);
        assertPutRequest(requests.getAllValues().get(2), "v3-activities-b", "v3-activity", content.length);
        assertPutRequest(requests.getAllValues().get(3), "v3-summaries", "v3-record", content.length);
    }

    @Test
    public void constructsAndClosesTheV2ClientWithConfiguredRegion() {
        S3MessagingService service = new S3MessagingService("v2-summaries", "v2-activities", "v3-summaries", "v3-activities",
                Region.US_EAST_2.id());

        assertEquals("v2-activities", service.getV2ActivitiesBucketName());
        service.close();
    }

    @Test
    public void enablesCrossRegionAccessAndUsesConfiguredOrDefaultRegion() {
        S3MessagingService configuredService = new S3MessagingService("v2-summaries", "v2-activities", "v3-summaries",
                "v3-activities", Region.EU_WEST_1.id());
        S3Client configuredClient = (S3Client) ReflectionTestUtils.getField(configuredService, "s3");
        try {
            assertTrue(configuredClient.serviceClientConfiguration().crossRegionAccessEnabled());
            assertEquals(Region.EU_WEST_1, configuredClient.serviceClientConfiguration().region());
        } finally {
            configuredService.close();
        }

        S3MessagingService defaultService = new S3MessagingService("v2-summaries", "v2-activities", "v3-summaries",
                "v3-activities", (String) null);
        S3Client defaultClient = (S3Client) ReflectionTestUtils.getField(defaultService, "s3");
        try {
            assertTrue(defaultClient.serviceClientConfiguration().crossRegionAccessEnabled());
            assertEquals(Region.US_EAST_2, defaultClient.serviceClientConfiguration().region());
        } finally {
            defaultService.close();
        }
    }

    @Test
    public void v3ActivityBucketsRemainShardedByOrcidSuffix() {
        S3MessagingService service = createService();

        assertEquals("v3-activities-a", service.getV3ActivitiesBucketName("0000-0000-0000-0000"));
        assertEquals("v3-activities-b", service.getV3ActivitiesBucketName("0000-0000-0000-0004"));
        assertEquals("v3-activities-c", service.getV3ActivitiesBucketName("0000-0000-0000-0008"));
    }

    @Test
    public void missingObjectAfterDeleteFailureIsTreatedAsRemoved() {
        doThrow(s3Exception(500)).when(s3).deleteObject(any(DeleteObjectRequest.class));
        doThrow(s3Exception(404)).when(s3).headObject(any(HeadObjectRequest.class));

        assertTrue(createService().safelyRemoveV2Activity("missing-key"));

        verify(s3, times(1)).deleteObject(any(DeleteObjectRequest.class));
        verify(s3, times(1)).headObject(any(HeadObjectRequest.class));
    }

    @Test
    public void accessDeniedDuringExistenceCheckIsPropagated() {
        doThrow(s3Exception(500)).when(s3).deleteObject(any(DeleteObjectRequest.class));
        doThrow(s3Exception(403)).when(s3).headObject(any(HeadObjectRequest.class));

        try {
            createService().safelyRemoveV2Activity("private-key");
            fail("Expected the access-denied exception to propagate");
        } catch (S3Exception e) {
            assertEquals(403, e.statusCode());
        }

        verify(s3, times(1)).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    public void deleteFailureRetriesWhenObjectStillExists() {
        when(s3.deleteObject(any(DeleteObjectRequest.class))).thenThrow(s3Exception(500))
                .thenReturn(DeleteObjectResponse.builder().build());
        when(s3.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder().build());
        S3MessagingService service = new S3MessagingService("v2-summaries", "v2-activities", "v3-summaries", "v3-activities", s3) {
            @Override
            protected void waitBeforeRetry() {
            }
        };

        assertTrue(service.safelyRemoveV2Activity("retry-key"));

        verify(s3, times(2)).deleteObject(any(DeleteObjectRequest.class));
        verify(s3, times(1)).headObject(any(HeadObjectRequest.class));
    }

    private S3MessagingService createService() {
        return new S3MessagingService("v2-summaries", "v2-activities", "v3-summaries", "v3-activities", s3);
    }

    private S3Exception s3Exception(int statusCode) {
        return (S3Exception) S3Exception.builder().statusCode(statusCode).build();
    }

    private void assertPutRequest(PutObjectRequest request, String bucket, String key, int contentLength) {
        assertEquals(bucket, request.bucket());
        assertEquals(key, request.key());
        assertEquals(MediaType.APPLICATION_XML, request.contentType());
        assertEquals(Long.valueOf(contentLength), request.contentLength());
    }
}