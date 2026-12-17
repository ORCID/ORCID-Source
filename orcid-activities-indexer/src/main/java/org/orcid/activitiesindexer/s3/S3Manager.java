/**
 * =============================================================================
 *
 * ORCID (R) Open Source
 * http://orcid.org
 *
 * Copyright (c) 2012-2014 ORCID, Inc.
 * Licensed under an MIT-Style License (MIT)
 * http://orcid.org/open-source-license
 *
 * This copyright and license information (including a link to the full license)
 * shall be included in its entirety in all copies or substantial portion of
 * the software.
 *
 * =============================================================================
 */
package org.orcid.activitiesindexer.s3;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import jakarta.annotation.Resource;
import jakarta.ws.rs.core.MediaType;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Marshaller;

import org.orcid.activitiesindexer.persistence.util.ActivityType;
import org.orcid.jaxb.model.error_v2.OrcidError;
import org.orcid.jaxb.model.message.OrcidDeprecated;
import org.orcid.jaxb.model.message.OrcidMessage;
import org.orcid.jaxb.model.record.summary_v2.ActivitiesSummary;
import org.orcid.jaxb.model.record_v2.Activity;
import org.orcid.jaxb.model.record_v2.Education;
import org.orcid.jaxb.model.record_v2.Employment;
import org.orcid.jaxb.model.record_v2.Funding;
import org.orcid.jaxb.model.record_v2.PeerReview;
import org.orcid.jaxb.model.record_v2.Record;
import org.orcid.jaxb.model.record_v2.Work;
import org.orcid.utils.DateUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.module.jaxb.JaxbAnnotationModule;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

@Component
public class S3Manager {

    Logger LOG = LoggerFactory.getLogger(S3Manager.class);

    private final ObjectMapper mapper;

    private final String bucketPrefix;

    @Resource
    private S3MessagingService s3MessagingService;

    private final JAXBContext jaxbContext_1_2_api;
    private final JAXBContext jaxbContext_2_0_api;
    private final JAXBContext jaxbContext_2_0_activities_api;

    @Value("${org.orcid.message-listener.index.s3.search.max_elements:3000}")
    private Integer maxElements;

    public void setS3MessagingService(S3MessagingService s3MessagingService) {
        this.s3MessagingService = s3MessagingService;
    }

    /**
     * Writes a profile to S3
     * 
     * @param writeToFileNotS3
     *            if true, write to local file system temp directory instead of
     *            S3
     * @throws JAXBException
     */
    @Autowired
    public S3Manager(@Value("${org.orcid.message-listener.s3.bucket_prefix}") String bucketPrefix) throws JAXBException {
        mapper = new ObjectMapper();
        JaxbAnnotationModule module = new JaxbAnnotationModule();
        mapper.registerModule(module);
        mapper.configure(SerializationFeature.INDENT_OUTPUT, true);

        this.bucketPrefix = bucketPrefix;

        // Initialize JAXBContext
        this.jaxbContext_1_2_api = JAXBContext.newInstance(OrcidMessage.class, OrcidDeprecated.class);
        this.jaxbContext_2_0_api = JAXBContext.newInstance(Record.class, ActivitiesSummary.class, OrcidError.class);
        this.jaxbContext_2_0_activities_api = JAXBContext.newInstance(Education.class, Employment.class, Funding.class, Work.class, PeerReview.class);
    }

    @Deprecated
    public void updateS3(String orcid, byte[] element, String mediaType) throws IOException {
        if (S3MessageProcessor.VND_ORCID_XML.equals(mediaType)) {
            s3MessagingService.send(getBucketName("api-1-2", "xml", orcid), orcid + ".xml", element, mediaType);
        } else {
            s3MessagingService.send(getBucketName("api-1-2", "json", orcid), orcid + ".json", element, mediaType);
        }
    }

    @Deprecated
    public void updateS3(String orcid, Object object) throws IOException, JAXBException {
        // API 1.2
        if (OrcidMessage.class.isAssignableFrom(object.getClass())) {
            OrcidMessage orcidProfile = (OrcidMessage) object;
            putJsonElement(orcid, orcidProfile);
            putXmlElement(orcid, orcidProfile);
            return;
        }

        // API 1.2 ERROR
        if (OrcidDeprecated.class.isAssignableFrom(object.getClass())) {
            OrcidDeprecated error = (OrcidDeprecated) object;
            putJsonElement(orcid, error);
            putXmlElement(orcid, error);
            return;
        }

        // API 2.0
        if (Record.class.isAssignableFrom(object.getClass())) {
            Record record = (Record) object;
            putJsonElement(orcid, record);
            putXmlElement(orcid, record);
            return;
        }

        // API 2.0 Activities
        if (ActivitiesSummary.class.isAssignableFrom(object.getClass())) {
            ActivitiesSummary as = (ActivitiesSummary) object;
            putJsonElement(orcid, as);
            putXmlElement(orcid, as);
            return;
        }

        // API 2.0 Error
        if (OrcidError.class.isAssignableFrom(object.getClass())) {
            OrcidError error = (OrcidError) object;
            putJsonElement(orcid, error, false);
            putXmlElement(orcid, error, false);
            return;
        }
    }

    public void setErrorOnActivitiesBucket(String orcid, OrcidError error) throws IOException, JAXBException {
        putJsonElement(orcid, error, true);
        putXmlElement(orcid, error, true);
    }

    @Deprecated
    private void putJsonElement(String orcid, OrcidMessage profile) throws JsonProcessingException {
        String bucket = getBucketName("api-1-2", "json", orcid);
        s3MessagingService.send(bucket, orcid + ".json", toJson(profile), MediaType.APPLICATION_JSON);
    }

    @Deprecated
    private void putXmlElement(String orcid, OrcidMessage profile) throws IOException, JAXBException {
        String bucket = getBucketName("api-1-2", "xml", orcid);
        s3MessagingService.send(bucket, orcid + ".xml", toXML(profile), MediaType.APPLICATION_XML);
    }

    private void putJsonElement(String orcid, OrcidDeprecated error) throws JsonProcessingException {
        String bucket = getBucketName("api-1-2", "json", orcid);
        s3MessagingService.send(bucket, orcid + ".json", toJson(error), MediaType.APPLICATION_JSON);
    }

    private void putXmlElement(String orcid, OrcidDeprecated error) throws IOException, JAXBException {
        String bucket = getBucketName("api-1-2", "xml", orcid);
        s3MessagingService.send(bucket, orcid + ".xml", toXML(error), MediaType.APPLICATION_XML);
    }

    private void putJsonElement(String orcid, Record record) throws JsonProcessingException {
        String bucket = getBucketName("api-2-0", "json", orcid);
        s3MessagingService.send(bucket, orcid + ".json", toJson(record), MediaType.APPLICATION_JSON);
    }

    private void putXmlElement(String orcid, Record record) throws IOException, JAXBException {
        String bucket = getBucketName("api-2-0", "xml", orcid);
        s3MessagingService.send(bucket, orcid + ".xml", toXML(record), MediaType.APPLICATION_XML);
    }

    private void putJsonElement(String orcid, ActivitiesSummary as) throws JsonProcessingException {
        String bucket = getBucketName("api-2-0-activities", "json", orcid);
        s3MessagingService.send(bucket, orcid + "_activities.json", toJson(as), MediaType.APPLICATION_JSON);
    }

    private void putXmlElement(String orcid, ActivitiesSummary as) throws IOException, JAXBException {
        String bucket = getBucketName("api-2-0-activities", "xml", orcid);
        s3MessagingService.send(bucket, orcid + "_activities.xml", toXML(as), MediaType.APPLICATION_XML);
    }

    private void putJsonElement(String orcid, OrcidError error, boolean activities) throws JsonProcessingException {
        if (activities) {
            String bucket = getBucketName("api-2-0-activities", "json", orcid);
            s3MessagingService.send(bucket, orcid + "_activities.json", toJson(error), MediaType.APPLICATION_JSON);
        } else {
            String bucket = getBucketName("api-2-0", "json", orcid);
            s3MessagingService.send(bucket, orcid + ".json", toJson(error), MediaType.APPLICATION_JSON);
        }
    }

    private void putXmlElement(String orcid, OrcidError error, boolean activities) throws IOException, JAXBException {
        if (activities) {
            String bucket = getBucketName("api-2-0-activities", "xml", orcid);
            s3MessagingService.send(bucket, orcid + "_activities.xml", toXML(error), MediaType.APPLICATION_XML);
        } else {
            String bucket = getBucketName("api-2-0", "xml", orcid);
            s3MessagingService.send(bucket, orcid + ".xml", toXML(error), MediaType.APPLICATION_XML);
        }
    }

    private byte[] toJson(Object object) throws JsonProcessingException {
        return mapper.writeValueAsBytes(object);
    }

    private byte[] toXML(Object object) throws JAXBException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Marshaller marshaller = null;
        Class<?> c = object.getClass();
        if (OrcidMessage.class.isAssignableFrom(c) || OrcidDeprecated.class.isAssignableFrom(c)) {
            marshaller = jaxbContext_1_2_api.createMarshaller();
        } else if (Record.class.isAssignableFrom(c) || ActivitiesSummary.class.isAssignableFrom(c) || OrcidError.class.isAssignableFrom(c)) {
            marshaller = jaxbContext_2_0_api.createMarshaller();
        } else if (Education.class.isAssignableFrom(c) || Employment.class.isAssignableFrom(c) || Funding.class.isAssignableFrom(c) || Work.class.isAssignableFrom(c)
                || PeerReview.class.isAssignableFrom(c)) {
            marshaller = jaxbContext_2_0_activities_api.createMarshaller();
        } else {
            throw new IllegalArgumentException("Unable to unmarshall class " + c);
        }
        marshaller.setProperty(Marshaller.JAXB_FORMATTED_OUTPUT, Boolean.TRUE);
        marshaller.marshal(object, baos);
        return baos.toByteArray();
    }

    public String getBucketName(String apiVersion, String format, String orcid) {
        if (bucketPrefix.endsWith("-dev") || bucketPrefix.endsWith("-qa") || bucketPrefix.endsWith("-sandbox")) {
            return bucketPrefix + "-all";
        } else {
            String c = String.valueOf(orcid.charAt(orcid.length() - 1));
            if ("X".equals(c)) {
                c = "x";
            }
            return bucketPrefix + '-' + apiVersion + '-' + format + '-' + c;
        }
    }

    public void uploadRecordSummary(String orcid, Record record) throws JAXBException, JsonProcessingException {
        Date lastModified = DateUtils.convertToDate(record.getHistory().getLastModifiedDate().getValue());
        // Upload XML
        String xmlElementName = getElementName(orcid, "xml");
        byte[] xmlElement = toXML(record);
        s3MessagingService.send(xmlElementName, xmlElement, MediaType.APPLICATION_XML, lastModified);

        // Upload JSON
        String jsonElementName = getElementName(orcid, "json");
        byte[] jsonElement = toJson(record);
        s3MessagingService.send(jsonElementName, jsonElement, MediaType.APPLICATION_JSON, lastModified);
    }

    public void uploadActivity(String orcid, String putCode, Activity activity) throws JAXBException, JsonProcessingException {
        Date lastModified = DateUtils.convertToDate(activity.getLastModifiedDate().getValue());
        // Upload XML
        String xmlElementName = getElementName(orcid, putCode, ActivityType.inferFromActivity(activity), "xml");
        byte[] xmlElement = toXML(activity);
        s3MessagingService.send(xmlElementName, xmlElement, MediaType.APPLICATION_XML, lastModified);

        // Upload JSON
        String jsonElementName = getElementName(orcid, putCode, ActivityType.inferFromActivity(activity), "json");
        byte[] jsonElement = toJson(activity);
        s3MessagingService.send(jsonElementName, jsonElement, MediaType.APPLICATION_JSON, lastModified);
    }

    public void uploadOrcidError(String orcid, OrcidError error) throws JAXBException, JsonProcessingException {
        Date lastModified = new Date();

        // Upload XML
        String xmlElementName = getElementName(orcid, "xml");
        byte[] xmlElement = toXML(error);
        s3MessagingService.send(xmlElementName, xmlElement, MediaType.APPLICATION_XML, lastModified);

        // Upload JSON
        String jsonElementName = getElementName(orcid, "json");
        byte[] jsonElement = toJson(error);
        s3MessagingService.send(jsonElementName, jsonElement, MediaType.APPLICATION_JSON, lastModified);
    }

    public Map<ActivityType, Map<String, S3Object>> searchActivities(String orcid) {
        Map<ActivityType, Map<String, S3Object>> activitiesOnS3 = new HashMap<ActivityType, Map<String, S3Object>>();

        Map<String, S3Object> educations = new HashMap<String, S3Object>();
        Map<String, S3Object> employments = new HashMap<String, S3Object>();
        Map<String, S3Object> fundings = new HashMap<String, S3Object>();
        Map<String, S3Object> works = new HashMap<String, S3Object>();
        Map<String, S3Object> peerReviews = new HashMap<String, S3Object>();

        activitiesOnS3.put(ActivityType.EDUCATIONS, educations);
        activitiesOnS3.put(ActivityType.EMPLOYMENTS, employments);
        activitiesOnS3.put(ActivityType.FUNDINGS, fundings);
        activitiesOnS3.put(ActivityType.WORKS, works);
        activitiesOnS3.put(ActivityType.PEER_REVIEWS, peerReviews);

        String prefix = buildPrefix(orcid);
        ListObjectsV2Request req = ListObjectsV2Request.builder().bucket(s3MessagingService.getBucketName()).prefix(prefix).maxKeys(maxElements).build();
        ListObjectsV2Response objects;
        do {
            objects = s3MessagingService.listObjects(req);
            for (S3Object object : objects.contents()) {
                String activityPath = object.key();
                String putCode = getActivityPutCode(activityPath);
                // To improve performance, sort these if/else based on
                // https://orcid.org/statistics, were the type with more
                // elements should go on top
                if (activityPath.contains(ActivityType.WORKS.getPathDiscriminator())) {
                    works.put(putCode, object);
                } else if (activityPath.contains(ActivityType.EDUCATIONS.getPathDiscriminator())) {
                    educations.put(putCode, object);
                } else if (activityPath.contains(ActivityType.EMPLOYMENTS.getPathDiscriminator())) {
                    employments.put(putCode, object);
                } else if (activityPath.contains(ActivityType.FUNDINGS.getPathDiscriminator())) {
                    fundings.put(putCode, object);
                } else if (activityPath.contains(ActivityType.PEER_REVIEWS.getPathDiscriminator())) {
                    peerReviews.put(putCode, object);
                }
            }
            req = req.toBuilder().continuationToken(objects.nextContinuationToken()).build();
        } while (Boolean.TRUE.equals(objects.isTruncated()));

        return activitiesOnS3;
    }

    public void removeActivity(String orcid, String putCode, ActivityType type) {
        // Delete the XML activity file
        s3MessagingService.removeElement(getElementName(orcid, putCode, type, "xml"));
        // Delete the JSON activity file
        s3MessagingService.removeElement(getElementName(orcid, putCode, type, "json"));
    }

    public void clearActivities(String orcid) {
        String prefix = orcid.substring(16) + "/activities/" + orcid;
        ListObjectsV2Request req = ListObjectsV2Request.builder().bucket(s3MessagingService.getBucketName()).prefix(prefix).maxKeys(maxElements).build();
        ListObjectsV2Response objects;
        do {
            objects = s3MessagingService.listObjects(req);
            for (S3Object object : objects.contents()) {
                String elementName = object.key();
                s3MessagingService.removeElement(elementName);
            }
            req = req.toBuilder().continuationToken(objects.nextContinuationToken()).build();
        } while (Boolean.TRUE.equals(objects.isTruncated()));
    }

    public void clearActivitiesByType(String orcid, ActivityType type) {
        // Clear xml activities
        removeElements(buildPrefix(orcid, type, "xml"));
        // Clear json activities
        removeElements(buildPrefix(orcid, type, "json"));
    }

    private void removeElements(String prefix) {
        ListObjectsV2Request req = ListObjectsV2Request.builder().bucket(s3MessagingService.getBucketName()).prefix(prefix).maxKeys(maxElements).build();

        ListObjectsV2Response objects;
        do {
            objects = s3MessagingService.listObjects(req);
            for (S3Object object : objects.contents()) {
                String elementName = object.key();
                s3MessagingService.removeElement(elementName);
            }
            req = req.toBuilder().continuationToken(objects.nextContinuationToken()).build();
        } while (Boolean.TRUE.equals(objects.isTruncated()));
    }

    private String getElementName(String orcid, String format) {
        return orcid.substring(16) + "/summaries/" + format + "/" + orcid + "." + format;
    }

    private String getElementName(String orcid, String putCode, ActivityType type, String format) {
        return orcid.substring(16) + "/activities/" + orcid + "/" + format + type.getPathDiscriminator() + orcid + "_" + type.getValue() + "_" + putCode + "." + format;
    }

    private String getActivityPutCode(String activityPath) {
        return activityPath.substring(activityPath.lastIndexOf('_') + 1, activityPath.lastIndexOf('.'));
    }

    private String buildPrefix(String orcid) {
        return orcid.substring(16) + "/activities/" + orcid + "/xml/";
    }

    private String buildPrefix(String orcid, ActivityType type, String format) {
        return orcid.substring(16) + "/activities/" + orcid + "/" + format + "/" + type.getValue();
    }
}
