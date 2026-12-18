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

import java.util.Date;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

@Component
public class S3MessagingService {

    private static final Logger LOG = LoggerFactory.getLogger(S3MessagingService.class);

    private final S3Client s3;

    private final String bucketName;

    public String getBucketName() {
        return this.bucketName;
    }

    /**
     * Initialize the Amazon S3 connection object
     * 
     * @param secretKey
     *            Secret key to connect to S3
     * @param accessKey
     *            Access key to connect to S3
     */
    @Autowired
    public S3MessagingService(@Value("${org.orcid.message-listener.s3.secretKey}") String secretKey,
            @Value("${org.orcid.message-listener.s3.accessKey}") String accessKey,
            @Value("${org.orcid.message-listener.index.bucket_name}") String bucketName,
            @Value("${org.orcid.aws.region:us-east-2}") String awsRegion) {
        this(bucketName, createClient(accessKey, secretKey, awsRegion));
    }

    S3MessagingService(String bucketName, S3Client s3) {
        this.s3 = s3;
        this.bucketName = bucketName;
    }

    private static S3Client createClient(String accessKey, String secretKey, String awsRegion) {
        try {
            return S3Client.builder()
                    .region(Region.of(awsRegion == null || awsRegion.isBlank() ? Region.US_EAST_2.id() : awsRegion))
                    .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                    .crossRegionAccessEnabled(true)
                    .httpClientBuilder(UrlConnectionHttpClient.builder())
                    .build();
        } catch (RuntimeException e) {
            LOG.error("Unable to connect to the Amazon S3 service", e);
            throw e;
        }
    }

    @PreDestroy
    public void close() {
        s3.close();
    }

    /**
     * Sends the content to the given bucket
     * 
     * @param bucketName
     *            The name of the bucket.
     * @param elementName
     *            The name of the object to create.
     * @param elementContent
     *            the content of the object to create.
     * 
     * @return true if the element was correctly sent to the bucket
     * 
     **/
    public boolean send(String bucketName, String elementName, byte[] elementContent, String contentType) {
        putItem(bucketName, elementName, elementContent, contentType);
        return true;
    }

    public boolean send(String elementName, byte[] elementContent, String contentType, Date lastModified) {
        putItem(bucketName, elementName, elementContent, contentType);
        return true;
    }

    private void putItem(String bucketName, String elementName, byte[] elementContent, String contentType) {
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucketName)
                .key(elementName)
                .contentType(contentType)
                .contentLength((long) elementContent.length)
                .build();
        s3.putObject(request, RequestBody.fromBytes(elementContent));
    }

    public ListObjectsV2Response listObjects(ListObjectsV2Request request) {
        return s3.listObjectsV2(request);
    }

    public void removeElement(String elementName) {
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucketName).key(elementName).build());
    }
}
