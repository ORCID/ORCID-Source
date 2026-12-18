package org.orcid.scheduler.autospam.cli;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

public class AutoLockSpamRecordsTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void readsS3CsvAndClosesResponseAndClient() throws Exception {
        S3Client s3 = mock(S3Client.class);
        TrackingInputStream inputStream = new TrackingInputStream(csv().getBytes());
        ResponseInputStream<GetObjectResponse> response = new ResponseInputStream<>(GetObjectResponse.builder().build(), inputStream);
        when(s3.getObject(any(GetObjectRequest.class))).thenReturn(response);
        AutoLockSpamRecords records = withS3Client(s3);
        setField(records, "SPAM_BUCKET", "scheduled-spam");
        setField(records, "ORCID_S3_SPAM_FILE", "spam.csv");

        List<String> spamIds = invokeGetAllSpamIDs(records, true);

        assertEquals(Arrays.asList("0000-0000-0000-0001", "0000-0000-0000-0002"), spamIds);
        assertTrue(inputStream.closed);
        ArgumentCaptor<GetObjectRequest> request = ArgumentCaptor.forClass(GetObjectRequest.class);
        verify(s3).getObject(request.capture());
        assertEquals("scheduled-spam", request.getValue().bucket());
        assertEquals("spam.csv", request.getValue().key());
        verify(s3).close();
    }

    @Test
    public void readsTheConfiguredLocalFileWithoutCreatingAnS3Client() throws Exception {
        AutoLockSpamRecords records = new AutoLockSpamRecords() {
            @Override
            protected S3Client createS3Client() {
                throw new AssertionError("Local-file mode must not create an S3 client");
            }
        };
        java.io.File csvFile = temporaryFolder.newFile("spam.csv");
        Files.write(csvFile.toPath(), csv().getBytes());
        setField(records, "ORCID_SPAM_FILE", csvFile.getAbsolutePath());

        List<String> spamIds = invokeGetAllSpamIDs(records, false);

        assertEquals(Arrays.asList("0000-0000-0000-0001", "0000-0000-0000-0002"), spamIds);
    }

    @Test
    public void propagatesS3ErrorsAndClosesTheClient() throws Exception {
        S3Client s3 = mock(S3Client.class);
        when(s3.getObject(any(GetObjectRequest.class))).thenThrow(s3Exception(403));
        AutoLockSpamRecords records = withS3Client(s3);

        try {
            invokeGetAllSpamIDs(records, true);
            fail("Expected the S3 error to propagate");
        } catch (S3Exception e) {
            assertEquals(403, e.statusCode());
        }

        verify(s3).close();
    }

    @Test
    public void constructsAndClosesTheV2ClientWithoutRequestingCredentials() {
        try (S3Client s3 = new AutoLockSpamRecords().createS3Client()) {
            assertNotNull(s3);
            assertTrue(s3.serviceClientConfiguration().crossRegionAccessEnabled());
            assertEquals(Region.US_EAST_2, s3.serviceClientConfiguration().region());
        }
    }

    @Test
    public void usesTheConfiguredRegionForTheS3Client() throws Exception {
        AutoLockSpamRecords records = new AutoLockSpamRecords();
        setField(records, "awsRegion", Region.EU_WEST_1.id());

        try (S3Client s3 = records.createS3Client()) {
            assertEquals(Region.EU_WEST_1, s3.serviceClientConfiguration().region());
            assertTrue(s3.serviceClientConfiguration().crossRegionAccessEnabled());
        }
    }

    private AutoLockSpamRecords withS3Client(S3Client s3) {
        return new AutoLockSpamRecords() {
            @Override
            protected S3Client createS3Client() {
                return s3;
            }
        };
    }

    @SuppressWarnings("unchecked")
    private List<String> invokeGetAllSpamIDs(AutoLockSpamRecords records, boolean fromS3) {
        return (List<String>) ReflectionTestUtils.invokeMethod(records, "getAllSpamIDs", fromS3);
    }

    private String csv() {
        return "orcid\n0000-0000-0000-0001\n0000-0000-0000-0002\n";
    }

    private S3Exception s3Exception(int statusCode) {
        return (S3Exception) S3Exception.builder().statusCode(statusCode).build();
    }

    private void setField(AutoLockSpamRecords records, String name, String value) throws Exception {
        Field field = AutoLockSpamRecords.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(records, value);
    }

    private static class TrackingInputStream extends ByteArrayInputStream {
        private boolean closed;

        private TrackingInputStream(byte[] content) {
            super(content);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}