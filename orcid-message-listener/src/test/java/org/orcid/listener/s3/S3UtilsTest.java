package org.orcid.listener.s3;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketLocationConstraint;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

public class S3UtilsTest {

    @Mock
    private S3Client s3;

    @Before
    public void before() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void createsIrelandBucketWhenHeadBucketConfirmsMissing() {
        doThrow(s3Exception(404)).when(s3).headBucket(any(HeadBucketRequest.class));

        S3Utils.createBucketIfMissing(s3, "orcid-test-api-2-0-json-1");

        ArgumentCaptor<CreateBucketRequest> request = ArgumentCaptor.forClass(CreateBucketRequest.class);
        verify(s3).createBucket(request.capture());
        assertEquals("orcid-test-api-2-0-json-1", request.getValue().bucket());
        assertEquals(BucketLocationConstraint.EU_WEST_1, request.getValue().createBucketConfiguration().locationConstraint());
    }

    @Test
    public void existingBucketIsNotCreatedAgain() {
        when(s3.headBucket(any(HeadBucketRequest.class))).thenReturn(HeadBucketResponse.builder().build());

        S3Utils.createBucketIfMissing(s3, "existing-bucket");

        verify(s3, times(0)).createBucket(any(CreateBucketRequest.class));
    }

    @Test
    public void permissionFailureDoesNotCreateBucket() {
        doThrow(s3Exception(403)).when(s3).headBucket(any(HeadBucketRequest.class));

        try {
            S3Utils.createBucketIfMissing(s3, "private-bucket");
            fail("Expected the access-denied exception to propagate");
        } catch (S3Exception e) {
            assertEquals(403, e.statusCode());
        }

        verify(s3, times(0)).createBucket(any(CreateBucketRequest.class));
    }

    private S3Exception s3Exception(int statusCode) {
        return (S3Exception) S3Exception.builder().statusCode(statusCode).build();
    }
}