package org.orcid.listener.s3;

import java.util.Date;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

@Component
public class S3MessagingService {

    private static final Logger LOG = LoggerFactory.getLogger(S3MessagingService.class);

    private final S3Client s3;

    private final String v2SummariesBucketName;
    
    private final String v2ActivitiesBucketName;
    
    private final String v3SummariesBucketName;
    
    private final String v3ActivitiesBucketName;
    
    /**
     * Initialize the Amazon S3 connection object
     */
    @Autowired
    public S3MessagingService(@Value("${org.orcid.message-listener.index.summaries.bucket_name}") String summariesBucketName,
            @Value("${org.orcid.message-listener.index.activities.bucket_name}") String activitiesBucketName,
            @Value("${org.orcid.message-listener.index.summaries.v3.bucket_name}") String v3SummariesBucketName, 
            @Value("${org.orcid.message-listener.index.activities.v3.bucket_name}") String v3ActivitiesBucketName,
            @Value("${org.orcid.aws.region:us-east-2}") String awsRegion) {
        this(summariesBucketName, activitiesBucketName, v3SummariesBucketName, v3ActivitiesBucketName,
                createClient(awsRegion));
    }

    S3MessagingService(String summariesBucketName, String activitiesBucketName, String v3SummariesBucketName,
            String v3ActivitiesBucketName, S3Client s3) {
        this.s3 = s3;
        this.v2SummariesBucketName = summariesBucketName;
        this.v2ActivitiesBucketName = activitiesBucketName;
        this.v3ActivitiesBucketName = v3ActivitiesBucketName;
        this.v3SummariesBucketName = v3SummariesBucketName;
    }

    private static S3Client createClient(String awsRegion) {
        try {
            Region region = Region.of(awsRegion == null || awsRegion.isBlank() ? Region.US_EAST_2.id() : awsRegion);

            LOG.warn("Using AWS region {}", region.id());

            return S3Client.builder()
                    .region(region)
                    .credentialsProvider(DefaultCredentialsProvider.create())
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

    public String getV2ActivitiesBucketName() {
        return v2ActivitiesBucketName;
    }

    public String getV3ActivitiesBucketName(String orcid) {
        char last = orcid.charAt(orcid.length() - 1);
        String bucketName = v3ActivitiesBucketName;
        switch(last){
        case '0':
        case '1':
        case '2':
        case '3':
            bucketName += "-a";
            break;
        case '4':
        case '5':
        case '6':
        case '7':
            bucketName += "-b";
            break;
        default: 
            bucketName += "-c";
            break;                
        }
        return bucketName;
    }    
    
    public ListObjectsV2Response listObjects(ListObjectsV2Request request) {
        return s3.listObjectsV2(request);
    }
    
    public boolean sendV2Item(String elementName, byte[] elementContent, String contentType, Date lastModified, boolean isActivity) {
        String bucketName = isActivity ? v2ActivitiesBucketName : v2SummariesBucketName;
        putItem(bucketName, elementName, elementContent, contentType);
        return true;
    }

    public boolean sendV3Item(String orcid, String elementName, byte[] elementContent, String contentType, Date lastModified, boolean isActivity) {
        String bucketName = isActivity ? getV3ActivitiesBucketName(orcid) : v3SummariesBucketName;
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
    
    public boolean safelyRemoveV2Activity(String elementName) {
        return safelyRemoveV2Activity(elementName, true);
    }
    
    public boolean safelyRemoveV3Activity(String orcid, String elementName) {
        return safelyRemoveV3Activity(orcid, elementName, true);
    }
    
    private boolean safelyRemoveV2Activity(String elementName, boolean retry) {
        try {
            removeV2Activity(elementName);
            return true;
        } catch (Exception e) {
            if(retry) {
                // If the element failed to be deleted, it might be because it doesn't exists anymore
                boolean elementExists = doesV2ActivityExists(elementName);
                if(elementExists) {
                    // If the element still exists, wait 10 secs and try one more time
                    waitBeforeRetry();
                    boolean wasRemoved = safelyRemoveV2Activity(elementName, false);
                    if(!wasRemoved) {
                        LOG.error("Unable to remove element " + elementName);
                    }
                    return wasRemoved;
                } else {
                    // If the element does not exists, then this is fine 
                    return true;
                }
            } else {
                LOG.error("Unable to remove element " + elementName);
                return false;
            }
        } 
    }
    
    private boolean safelyRemoveV3Activity(String orcid, String elementName, boolean retry) {
        try {
            removeV3Activity(orcid, elementName);
            return true;
        } catch (Exception e) {
            // If the element failed to be deleted, it might be because it doesn't exists anymore
            if(retry) {
                boolean elementExists = doesV3ActivityExists(orcid, elementName);
                if(elementExists) {
                    // If the element still exists, wait 10 secs and try one more time
                    waitBeforeRetry();
                    boolean wasRemoved = safelyRemoveV3Activity(orcid, elementName, false);
                    if(!wasRemoved) {
                        LOG.error("Unable to remove element " + elementName);
                    }
                    return wasRemoved;
                } else {
                    // If the element does not exists, then this is fine 
                    return true;
                }
            } else {
                LOG.error("Unable to remove element " + elementName);
                return false;
            }            
        }         
    }
    
    private void removeV2Activity(String elementName) {
        s3.deleteObject(DeleteObjectRequest.builder().bucket(v2ActivitiesBucketName).key(elementName).build());
    }
    
    private void removeV3Activity(String orcid, String elementName) {
        s3.deleteObject(DeleteObjectRequest.builder().bucket(getV3ActivitiesBucketName(orcid)).key(elementName).build());
    }
    
    private boolean doesV2ActivityExists(String elementName) {
        return doesObjectExist(v2ActivitiesBucketName, elementName);
    }
    
    private boolean doesV3ActivityExists(String orcid, String elementName) {
        return doesObjectExist(getV3ActivitiesBucketName(orcid), elementName);
    }

    private boolean doesObjectExist(String bucketName, String elementName) {
        try {
            s3.headObject(HeadObjectRequest.builder().bucket(bucketName).key(elementName).build());
            return true;
        } catch (S3Exception e) {
            if (isNotFound(e)) {
                return false;
            }
            throw e;
        }
    }

    private boolean isNotFound(S3Exception exception) {
        String errorCode = exception.awsErrorDetails() == null ? null : exception.awsErrorDetails().errorCode();
        return exception.statusCode() == 404 || "NoSuchKey".equals(errorCode) || "NotFound".equals(errorCode);
    }

    protected void waitBeforeRetry() {
        try {
            TimeUnit.SECONDS.sleep(10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
