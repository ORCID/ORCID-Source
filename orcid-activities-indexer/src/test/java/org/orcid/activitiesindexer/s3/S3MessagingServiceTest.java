package org.orcid.activitiesindexer.s3;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Date;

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
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

public class S3MessagingServiceTest {

    @Mock
    private S3Client s3;

    @Before
    public void before() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void uploadsPreserveBytesAndRequestMetadata() throws IOException {
        byte[] content = new byte[] { 10, 20, 30, 40 };
        S3MessagingService service = new S3MessagingService("configured-bucket", s3);

        service.send("explicit-bucket", "explicit-key", content, "application/json");
        service.send("configured-key", content, "application/xml", new Date());

        ArgumentCaptor<PutObjectRequest> requests = ArgumentCaptor.forClass(PutObjectRequest.class);
        ArgumentCaptor<RequestBody> bodies = ArgumentCaptor.forClass(RequestBody.class);
        verify(s3, times(2)).putObject(requests.capture(), bodies.capture());
        assertEquals("explicit-bucket", requests.getAllValues().get(0).bucket());
        assertEquals("explicit-key", requests.getAllValues().get(0).key());
        assertEquals("application/json", requests.getAllValues().get(0).contentType());
        assertEquals(Long.valueOf(content.length), requests.getAllValues().get(0).contentLength());
        assertArrayEquals(content, bodies.getAllValues().get(0).contentStreamProvider().newStream().readAllBytes());
        assertEquals("configured-bucket", requests.getAllValues().get(1).bucket());
        assertEquals("configured-key", requests.getAllValues().get(1).key());
        assertEquals("application/xml", requests.getAllValues().get(1).contentType());
        assertArrayEquals(content, bodies.getAllValues().get(1).contentStreamProvider().newStream().readAllBytes());
    }

    @Test
    public void listsWithV2RequestAndRemovesFromConfiguredBucket() {
        S3MessagingService service = new S3MessagingService("configured-bucket", s3);
        ListObjectsV2Request request = ListObjectsV2Request.builder().bucket("bucket").prefix("prefix").build();
        ListObjectsV2Response response = ListObjectsV2Response.builder().build();
        when(s3.listObjectsV2(request)).thenReturn(response);

        assertSame(response, service.listObjects(request));
        service.removeElement("element-key");

        verify(s3).listObjectsV2(request);
        ArgumentCaptor<DeleteObjectRequest> deleteRequest = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3).deleteObject(deleteRequest.capture());
        assertEquals("configured-bucket", deleteRequest.getValue().bucket());
        assertEquals("element-key", deleteRequest.getValue().key());
    }

    @Test
    public void closesOwnedClient() {
        new S3MessagingService("configured-bucket", s3).close();

        verify(s3).close();
    }

    @Test
    public void constructsAndClosesTheV2ClientWithConfiguredStaticCredentials() {
        S3MessagingService service = new S3MessagingService("secret-key", "access-key", "activities-bucket", Region.US_EAST_2.id());

        assertEquals("activities-bucket", service.getBucketName());
        service.close();
    }

    @Test
    public void enablesCrossRegionAccessAndUsesConfiguredOrDefaultRegion() {
        S3MessagingService configuredService = new S3MessagingService("secret-key", "access-key", "activities-bucket",
                Region.EU_WEST_1.id());
        S3Client configuredClient = (S3Client) ReflectionTestUtils.getField(configuredService, "s3");
        try {
            assertTrue(configuredClient.serviceClientConfiguration().crossRegionAccessEnabled());
            assertEquals(Region.EU_WEST_1, configuredClient.serviceClientConfiguration().region());
        } finally {
            configuredService.close();
        }

        S3MessagingService defaultService = new S3MessagingService("secret-key", "access-key", "activities-bucket", null);
        S3Client defaultClient = (S3Client) ReflectionTestUtils.getField(defaultService, "s3");
        try {
            assertTrue(defaultClient.serviceClientConfiguration().crossRegionAccessEnabled());
            assertEquals(Region.US_EAST_2, defaultClient.serviceClientConfiguration().region());
        } finally {
            defaultService.close();
        }
    }
}