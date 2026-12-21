package org.orcid.activitiesindexer.s3;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;

import jakarta.xml.bind.JAXBException;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import org.orcid.activitiesindexer.persistence.util.ActivityType;

import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

public class S3ManagerTest {

    private static final String ORCID = "0000-0000-0000-0000";

    private S3Manager manager;
    private S3MessagingService s3MessagingService;

    @Before
    public void before() throws JAXBException {
        s3MessagingService = mock(S3MessagingService.class);
        when(s3MessagingService.getBucketName()).thenReturn("activity-bucket");
        manager = new S3Manager("bucket-prefix");
        manager.setS3MessagingService(s3MessagingService);
    }

    @Test
    public void searchActivitiesUsesContinuationTokensAndV2ObjectTimestamps() {
        Instant workLastModified = Instant.parse("2024-01-02T03:04:05Z");
        Instant educationLastModified = Instant.parse("2024-01-03T03:04:05Z");
        S3Object work = S3Object.builder()
                .key("000/activities/" + ORCID + "/xml/works/" + ORCID + "_works_123.xml")
                .lastModified(workLastModified)
                .build();
        S3Object education = S3Object.builder()
                .key("000/activities/" + ORCID + "/xml/educations/" + ORCID + "_educations_456.xml")
                .lastModified(educationLastModified)
                .build();
        ListObjectsV2Response firstPage = ListObjectsV2Response.builder().contents(work).isTruncated(true)
                .nextContinuationToken("next-page").build();
        ListObjectsV2Response secondPage = ListObjectsV2Response.builder().contents(education).build();
        when(s3MessagingService.listObjects(any(ListObjectsV2Request.class))).thenReturn(firstPage, secondPage);

        Map<ActivityType, Map<String, S3Object>> activities = manager.searchActivities(ORCID);

        assertEquals(workLastModified, activities.get(ActivityType.WORKS).get("123").lastModified());
        assertEquals(educationLastModified, activities.get(ActivityType.EDUCATIONS).get("456").lastModified());
        ArgumentCaptor<ListObjectsV2Request> requests = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        verify(s3MessagingService, times(2)).listObjects(requests.capture());
        assertEquals("activity-bucket", requests.getAllValues().get(0).bucket());
        assertEquals("000/activities/" + ORCID + "/xml/", requests.getAllValues().get(0).prefix());
        assertEquals("next-page", requests.getAllValues().get(1).continuationToken());
    }

    @Test
    public void removeActivityDeletesBothXmlAndJsonObjects() {
        manager.removeActivity(ORCID, "123", ActivityType.WORKS);

        verify(s3MessagingService).removeElement("000/activities/" + ORCID + "/xml/works/" + ORCID + "_works_123.xml");
        verify(s3MessagingService).removeElement("000/activities/" + ORCID + "/json/works/" + ORCID + "_works_123.json");
    }

    @Test
    public void clearActivitiesByTypeListsEachFormatWithV2Prefix() {
        S3Object xml = S3Object.builder().key("xml-key").build();
        S3Object json = S3Object.builder().key("json-key").build();
        when(s3MessagingService.listObjects(any(ListObjectsV2Request.class)))
                .thenReturn(ListObjectsV2Response.builder().contents(xml).build(),
                        ListObjectsV2Response.builder().contents(json).build());

        manager.clearActivitiesByType(ORCID, ActivityType.WORKS);

        ArgumentCaptor<ListObjectsV2Request> requests = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        verify(s3MessagingService, times(2)).listObjects(requests.capture());
        assertEquals("000/activities/" + ORCID + "/xml/works", requests.getAllValues().get(0).prefix());
        assertEquals("000/activities/" + ORCID + "/json/works", requests.getAllValues().get(1).prefix());
        verify(s3MessagingService).removeElement(eq("xml-key"));
        verify(s3MessagingService).removeElement(eq("json-key"));
    }
}