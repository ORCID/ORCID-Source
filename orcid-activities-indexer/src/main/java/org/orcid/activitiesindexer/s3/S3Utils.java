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

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketLocationConstraint;
import software.amazon.awssdk.services.s3.model.CreateBucketConfiguration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

public class S3Utils {

    public static void main(String[] args) {
        if (args.length != 3) {
            throw new IllegalArgumentException("There must be 3 params: bucket prefix, key and secret");
        }

        String bucketPrefix = args[0];
        String accessKey = args[1];
        String secretKey = args[2];

        S3Utils.createBuckets(bucketPrefix, accessKey, secretKey);
    }

    // Create S3 buckets for a given prefix
    public static void createBuckets(String bucketPrefix, String accessKey, String secretKey) {
        Region region = configuredRegion();
        try (S3Client s3 = createS3Client(accessKey, secretKey, region)) {

            String api12JsonPrefix = bucketPrefix + "-api-1-2-json-";
            String api12XMLPrefix = bucketPrefix + "-api-1-2-xml-";
            String api20JsonPrefix = bucketPrefix + "-api-2-0-json-";
            String api20XMLPrefix = bucketPrefix + "-api-2-0-xml-";

            for (int i = 0; i <= 10; i++) {
                char lastCharacter = (i == 10 ? 'x' : Character.forDigit(i, 10));

                createBucketIfMissing(s3, api12JsonPrefix + lastCharacter, region);

                createBucketIfMissing(s3, api12XMLPrefix + lastCharacter, region);

                createBucketIfMissing(s3, api20JsonPrefix + lastCharacter, region);

                createBucketIfMissing(s3, api20XMLPrefix + lastCharacter, region);
            }
        }
    }

    static S3Client createS3Client(String accessKey, String secretKey) {
        return createS3Client(accessKey, secretKey, configuredRegion());
    }

    static S3Client createS3Client(String accessKey, String secretKey, Region region) {
        return S3Client.builder()
                .region(region)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .crossRegionAccessEnabled(true)
                .build();
    }

    static Region configuredRegion() {
        String region = System.getProperty("org.orcid.aws.region", Region.US_EAST_2.id());
        return Region.of(region == null || region.isBlank() ? Region.US_EAST_2.id() : region);
    }

    static void createBucketIfMissing(S3Client s3, String bucketName, Region region) {
        try {
            s3.headBucket(HeadBucketRequest.builder().bucket(bucketName).build());
        } catch (S3Exception e) {
            String errorCode = e.awsErrorDetails() == null ? null : e.awsErrorDetails().errorCode();
            if (e.statusCode() != 404 && !"NoSuchBucket".equals(errorCode) && !"NotFound".equals(errorCode)) {
                throw e;
            }
            CreateBucketRequest.Builder request = CreateBucketRequest.builder().bucket(bucketName);
            if (!Region.US_EAST_1.equals(region)) {
                request.createBucketConfiguration(CreateBucketConfiguration.builder()
                        .locationConstraint(BucketLocationConstraint.fromValue(region.id()))
                        .build());
            }
            s3.createBucket(request.build());
        }
    }
}
