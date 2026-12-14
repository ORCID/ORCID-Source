package org.orcid.persistence.dao;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.util.Arrays;
import java.util.Date;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import jakarta.annotation.Resource;

import org.junit.After;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.orcid.persistence.jpa.entities.PasswordResetLinkEntity;
import org.orcid.test.DBUnitTest;
import org.orcid.test.OrcidJUnit4ClassRunner;
import org.springframework.test.annotation.Rollback;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@RunWith(OrcidJUnit4ClassRunner.class)
@ContextConfiguration(locations = { "classpath:test-orcid-persistence-context.xml" })
public class PasswordResetLinkDaoTest extends DBUnitTest {

    private static final String TEST_ORCID = "4444-4444-4444-4442";

    @Resource(name = "passwordResetLinkDao")
    private PasswordResetLinkDao dao;

    @Resource(name = "pooledDataSource")
    private DataSource dataSource;

    @Resource(name = "transactionManager")
    private PlatformTransactionManager transactionManager;

    @BeforeClass
    public static void initDBUnitData() throws Exception {
        initDBUnitData(Arrays.asList("/data/SubjectEntityData.xml", "/data/SourceClientDetailsEntityData.xml", "/data/ProfileEntityData.xml"));
    }

    @AfterClass
    public static void removeDBUnitData() throws Exception {
        removeDBUnitData(Arrays.asList("/data/ProfileEntityData.xml", "/data/SubjectEntityData.xml"));
    }

    @Before
    public void requirePostgresAndClearMarker() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            Assume.assumeTrue("The atomic upsert uses PostgreSQL ON CONFLICT", "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName()));
        }
        removeMarker();
    }

    @After
    public void clearMarker() {
        removeMarker();
    }

    @Test
    @Transactional
    @Rollback(true)
    public void upsertCreatesAndReplacesMarkerAndRefreshesManagedEntity() {
        dao.saveLatest(TEST_ORCID, "first-fingerprint");
        PasswordResetLinkEntity marker = dao.findLatest(TEST_ORCID);
        assertNotNull(marker);
        assertEquals("first-fingerprint", marker.getTokenFingerprint());

        Date dateCreated = marker.getDateCreated();
        Date lastResendAt = new Date(System.currentTimeMillis() - 120_000L);
        marker.setLastResendAt(lastResendAt);
        marker.setUsed(true);

        dao.saveLatest(TEST_ORCID, "replacement-fingerprint");

        assertEquals("replacement-fingerprint", marker.getTokenFingerprint());
        assertFalse(marker.isUsed());
        assertEquals(lastResendAt, marker.getLastResendAt());
        assertEquals(dateCreated, marker.getDateCreated());
        assertEquals("replacement-fingerprint", dao.findLatest(TEST_ORCID).getTokenFingerprint());
    }

    @Test
    public void concurrentFirstIssuanceCreatesOneLatestMarker() throws Exception {
        int threadCount = 2;
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        try {
            Future<?> first = executor.submit(() -> issueAfterBarrier("first-fingerprint", ready, start));
            Future<?> second = executor.submit(() -> issueAfterBarrier("second-fingerprint", ready, start));
            assertTrue("Both issuance attempts should be ready", ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);

            PasswordResetLinkEntity marker = dao.findLatest(TEST_ORCID);
            assertNotNull(marker);
            assertTrue(Arrays.asList("first-fingerprint", "second-fingerprint").contains(marker.getTokenFingerprint()));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void issuanceWaitsForLockedResetLinkRow() throws Exception {
        dao.saveLatest(TEST_ORCID, "initial-fingerprint");
        CountDownLatch started = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<?> issuance = executor.submit(() -> {
                started.countDown();
                dao.saveLatest(TEST_ORCID, "replacement-fingerprint");
            });

            new TransactionTemplate(transactionManager).execute(status -> {
                assertNotNull(dao.findForUpdate(TEST_ORCID));
                assertTrue("The issuance attempt should start", await(started, 5, TimeUnit.SECONDS));
                pauseWhileHoldingLock();
                assertFalse("The upsert must wait for the reset-link row lock", issuance.isDone());
                return null;
            });

            issuance.get(10, TimeUnit.SECONDS);
            assertEquals("replacement-fingerprint", dao.findLatest(TEST_ORCID).getTokenFingerprint());
        } finally {
            executor.shutdownNow();
        }
    }

    private void issueAfterBarrier(String fingerprint, CountDownLatch ready, CountDownLatch start) {
        ready.countDown();
        if (!await(start, 5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting to start concurrent issuance");
        }
        dao.saveLatest(TEST_ORCID, fingerprint);
    }

    private boolean await(CountDownLatch latch, long timeout, TimeUnit unit) {
        try {
            return latch.await(timeout, unit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for concurrent issuance", e);
        }
    }

    private void removeMarker() {
        if (dao.findLatest(TEST_ORCID) != null) {
            dao.remove(TEST_ORCID);
        }
    }

    private void pauseWhileHoldingLock() {
        try {
            Thread.sleep(200L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while checking reset-link row locking", e);
        }
    }
}