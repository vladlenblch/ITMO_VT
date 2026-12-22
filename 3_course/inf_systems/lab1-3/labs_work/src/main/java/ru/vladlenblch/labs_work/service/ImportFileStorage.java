package ru.vladlenblch.labs_work.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.InputStream;
import java.net.URI;
import java.time.Duration;

@ApplicationScoped
public class ImportFileStorage {
    private final String bucket = System.getenv().getOrDefault("S3_BUCKET", "study-group-imports");
    private S3Client client;

    @PostConstruct
    void initialize() {
        String accessKey = System.getenv("S3_ACCESS_KEY");
        String secretKey = System.getenv("S3_SECRET_KEY");
        if (accessKey == null || accessKey.isBlank() || secretKey == null || secretKey.isBlank()) return;
        client = S3Client.builder()
                .endpointOverride(URI.create(System.getenv().getOrDefault("S3_ENDPOINT", "http://127.0.0.1:8333")))
                .region(Region.of(System.getenv().getOrDefault("S3_REGION", "us-east-1")))
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(3))
                        .socketTimeout(Duration.ofSeconds(10)))
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(10)))
                .build();
    }

    public void prepare(String objectKey, byte[] content) {
        try {
            client().putObject(request -> request.bucket(bucket).key(stagingKey(objectKey)).contentType("application/json"),
                    RequestBody.fromBytes(content));
        } catch (SdkException e) {
            throw new IllegalStateException("Не удалось сохранить файл импорта в S3", e);
        }
    }

    public InputStream open(String key) {
        try {
            return client().getObject(request -> request.bucket(bucket).key(key));
        } catch (SdkException e) {
            throw new IllegalStateException("Не удалось прочитать файл импорта из S3", e);
        }
    }

    public void commit(String objectKey) {
        String stagingKey = stagingKey(objectKey);
        publish(stagingKey, objectKey);
        delete(stagingKey);
    }

    public void rollback(String objectKey) {
        delete(stagingKey(objectKey));
    }

    private String stagingKey(String objectKey) {
        return "staging/" + objectKey.substring("imports/".length());
    }

    private void delete(String key) {
        try {
            client().deleteObject(request -> request.bucket(bucket).key(key));
        } catch (SdkException e) {
            throw new IllegalStateException("Не удалось удалить файл импорта из S3", e);
        }
    }

    private boolean exists(String key) {
        try {
            client().headObject(request -> request.bucket(bucket).key(key));
            return true;
        } catch (SdkException e) {
            if (e instanceof S3Exception response && response.statusCode() == 404) return false;
            throw new IllegalStateException("Не удалось проверить файл импорта в S3", e);
        }
    }

    private void publish(String stagingKey, String objectKey) {
        if (exists(objectKey)) return;
        try {
            client().copyObject(request -> request.sourceBucket(bucket).sourceKey(stagingKey)
                    .destinationBucket(bucket).destinationKey(objectKey));
        } catch (SdkException e) {
            throw new IllegalStateException("Не удалось опубликовать файл импорта в S3", e);
        }
    }

    private S3Client client() {
        if (client == null) throw new IllegalStateException("Задайте S3_ACCESS_KEY и S3_SECRET_KEY");
        return client;
    }

    @PreDestroy
    void close() {
        if (client != null) client.close();
    }
}
