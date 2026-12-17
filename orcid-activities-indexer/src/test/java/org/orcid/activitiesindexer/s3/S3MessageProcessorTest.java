package org.orcid.activitiesindexer.s3;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.orcid.activitiesindexer.orcid.Orcid20APIClient;
import org.orcid.activitiesindexer.persistence.managers.ActivitiesStatusManager;
import org.orcid.activitiesindexer.persistence.util.ActivityType;
import org.orcid.jaxb.model.common_v2.LastModifiedDate;
import org.orcid.jaxb.model.record.summary_v2.ActivitiesSummary;
import org.orcid.jaxb.model.record.summary_v2.WorkGroup;
import org.orcid.jaxb.model.record.summary_v2.WorkSummary;
import org.orcid.jaxb.model.record.summary_v2.Works;
import org.orcid.jaxb.model.record_v2.History;
import org.orcid.jaxb.model.record_v2.Record;
import org.orcid.jaxb.model.record_v2.Work;
import org.orcid.utils.DateUtils;

import software.amazon.awssdk.services.s3.model.S3Object;

public class S3MessageProcessorTest {

    private static final String ORCID = "0000-0000-0000-0000";

    @Mock
    private Orcid20APIClient orcid20ApiClient;

    @Mock
    private S3Manager s3Manager;

    @Mock
    private ActivitiesStatusManager activitiesStatusManager;

    private S3MessageProcessor processor;

    @Before
    public void before() throws Exception {
        MockitoAnnotations.initMocks(this);
        processor = new S3MessageProcessor();
        setField(processor, "orcid20ApiClient", orcid20ApiClient);
        setField(processor, "s3Manager", s3Manager);
        setField(processor, "activitiesStatusManager", activitiesStatusManager);
        setField(processor, "isActivitiesIndexerEnabled", true);
    }

    @Test
    public void uploadsWhenRecordTimestampIsNewerThanS3Object() throws Exception {
        Date objectTime = Date.from(Instant.parse("2024-01-01T00:00:00Z"));
        Date recordTime = Date.from(Instant.parse("2024-01-02T00:00:00Z"));
        WorkSummary summary = workSummary(recordTime);
        Work activity = new Work();
        when(orcid20ApiClient.fetchPublicRecord(ORCID)).thenReturn(recordWithWork(summary));
        when(s3Manager.searchActivities(ORCID)).thenReturn(existingActivities(objectTime));
        when(orcid20ApiClient.fetchWork(ORCID, 123L)).thenReturn(activity);

        processor.retry(ORCID, Arrays.asList(ActivityType.WORKS));

        verify(orcid20ApiClient).fetchWork(ORCID, 123L);
        verify(s3Manager).uploadActivity(ORCID, "123", activity);
        verify(activitiesStatusManager).markAsSent(ORCID, ActivityType.WORKS);
    }

    @Test
    public void doesNotUploadWhenS3ObjectTimestampIsNewerThanRecord() throws Exception {
        Date recordTime = Date.from(Instant.parse("2024-01-01T00:00:00Z"));
        Date objectTime = Date.from(Instant.parse("2024-01-02T00:00:00Z"));
        when(orcid20ApiClient.fetchPublicRecord(ORCID)).thenReturn(recordWithWork(workSummary(recordTime)));
        when(s3Manager.searchActivities(ORCID)).thenReturn(existingActivities(objectTime));

        processor.retry(ORCID, Arrays.asList(ActivityType.WORKS));

        verify(orcid20ApiClient, never()).fetchWork(ORCID, 123L);
        verify(s3Manager, never()).uploadActivity(eq(ORCID), eq("123"), any(Work.class));
        verify(activitiesStatusManager).markAsSent(ORCID, ActivityType.WORKS);
    }

    private Record recordWithWork(WorkSummary summary) {
        Record record = new Record();
        History history = new History();
        history.setClaimed(true);
        record.setHistory(history);

        WorkGroup workGroup = new WorkGroup();
        workGroup.getWorkSummary().add(summary);
        Works works = new Works();
        works.getWorkGroup().add(workGroup);
        ActivitiesSummary activitiesSummary = new ActivitiesSummary();
        activitiesSummary.setWorks(works);
        record.setActivitiesSummary(activitiesSummary);
        return record;
    }

    private Map<ActivityType, Map<String, S3Object>> existingActivities(Date lastModified) {
        Map<ActivityType, Map<String, S3Object>> existing = new HashMap<>();
        existing.put(ActivityType.WORKS, existingWork(lastModified));
        return existing;
    }

    private WorkSummary workSummary(Date lastModified) {
        LastModifiedDate date = new LastModifiedDate();
        date.setValue(DateUtils.convertToXMLGregorianCalendar(lastModified));
        WorkSummary summary = new WorkSummary();
        summary.setPutCode(123L);
        summary.setLastModifiedDate(date);
        return summary;
    }

    private Map<String, S3Object> existingWork(Date lastModified) {
        Map<String, S3Object> existing = new HashMap<>();
        existing.put("123", S3Object.builder().lastModified(lastModified.toInstant()).build());
        return existing;
    }

    private void setField(Object target, String name, Object value) throws Exception {
        Field field = S3MessageProcessor.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}