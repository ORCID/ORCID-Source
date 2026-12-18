package org.orcid.listener.s3;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketLocationConstraint;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

public class S3UtilsTest {

    @Mock
    private S3Client s3;

    private String previousAwsRegion;

    @Before
    public void before() {
        previousAwsRegion = System.getProperty("org.orcid.aws.region");
        MockitoAnnotations.initMocks(this);
    }

    @After
    public void restoreAwsRegion() {
        if (previousAwsRegion == null) {
            System.clearProperty("org.orcid.aws.region");
        } else {
            System.setProperty("org.orcid.aws.region", previousAwsRegion);
        }
    }

    @Test
    public void createsBucketInTheConfiguredRegionWhenHeadBucketConfirmsMissing() {
        doThrow(s3Exception(404)).when(s3).headBucket(any(HeadBucketRequest.class));

        S3Utils.createBucketIfMissing(s3, "orcid-test-api-2-0-json-1", Region.US_EAST_2);

        ArgumentCaptor<CreateBucketRequest> request = ArgumentCaptor.forClass(CreateBucketRequest.class);
        verify(s3).createBucket(request.capture());
        assertEquals("orcid-test-api-2-0-json-1", request.getValue().bucket());
        assertEquals(BucketLocationConstraint.US_EAST_2, request.getValue().createBucketConfiguration().locationConstraint());
    }

    @Test
    public void omitsLocationConstraintWhenCreatingBucketInUsEast1() {
        doThrow(s3Exception(404)).when(s3).headBucket(any(HeadBucketRequest.class));

        S3Utils.createBucketIfMissing(s3, "us-east-1-bucket", Region.US_EAST_1);

        ArgumentCaptor<CreateBucketRequest> request = ArgumentCaptor.forClass(CreateBucketRequest.class);
        verify(s3).createBucket(request.capture());
        assertEquals("us-east-1-bucket", request.getValue().bucket());
        assertEquals(null, request.getValue().createBucketConfiguration());
    }

    @Test
    public void existingBucketIsNotCreatedAgain() {
        when(s3.headBucket(any(HeadBucketRequest.class))).thenReturn(HeadBucketResponse.builder().build());

        S3Utils.createBucketIfMissing(s3, "existing-bucket", Region.US_EAST_2);

        verify(s3, times(0)).createBucket(any(CreateBucketRequest.class));
    }

    @Test
    public void permissionFailureDoesNotCreateBucket() {
        doThrow(s3Exception(403)).when(s3).headBucket(any(HeadBucketRequest.class));

        try {
            S3Utils.createBucketIfMissing(s3, "private-bucket", Region.US_EAST_2);
            fail("Expected the access-denied exception to propagate");
        } catch (S3Exception e) {
            assertEquals(403, e.statusCode());
        }

        verify(s3, times(0)).createBucket(any(CreateBucketRequest.class));
    }

    @Test
    public void utilityClientUsesTheDefaultAndConfiguredRegion() {
        System.clearProperty("org.orcid.aws.region");
        try (S3Client client = S3Utils.createS3Client("access-key", "secret-key")) {
            assertTrue(client.serviceClientConfiguration().crossRegionAccessEnabled());
            assertEquals(Region.US_EAST_2, client.serviceClientConfiguration().region());
        }

        System.setProperty("org.orcid.aws.region", Region.EU_WEST_1.id());
        try (S3Client client = S3Utils.createS3Client("access-key", "secret-key")) {
            assertTrue(client.serviceClientConfiguration().crossRegionAccessEnabled());
            assertEquals(Region.EU_WEST_1, client.serviceClientConfiguration().region());
        }
    }

    private S3Exception s3Exception(int statusCode) {
        return (S3Exception) S3Exception.builder().statusCode(statusCode).build();
    }
}