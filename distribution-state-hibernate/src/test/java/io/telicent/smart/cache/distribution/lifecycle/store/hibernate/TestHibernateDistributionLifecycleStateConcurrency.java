/**
 * Copyright (C) Telicent Ltd
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.telicent.smart.cache.distribution.lifecycle.store.hibernate;

import io.telicent.smart.cache.storage.hibernate.configuration.DatabaseConfiguration;
import io.telicent.smart.cache.storage.hibernate.configuration.h2.H2Configuration;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Verifies that the store can be used from several threads at once straight after it is created.
 * <p>
 * The first lookups after start-up work out, per entity class, which ID type is the natural ID, and remember the answer.
 * When that memo was a plain {@link java.util.HashMap}, concurrent first lookups could fail with a
 * {@link java.util.ConcurrentModificationException}, which the Documents HTTP ingester returned to clients as an HTTP
 * 500 for uploads sent together just after it started.
 * </p>
 */
public class TestHibernateDistributionLifecycleStateConcurrency {

    private static final int THREADS = 8;
    private static final int ROUNDS = 500;

    private static HibernateDistributionLifecycleStateStore openStore() {
        Properties props = H2Configuration.prepareInMemoryConnectionProperties(
                DatabaseConfiguration.builder().hostname("localhost").database("concurrency-" + UUID.randomUUID()).build());
        return new HibernateDistributionLifecycleStateStore(props);
    }

    @SuppressWarnings("unchecked")
    private static Map<Class<?>, Class<?>> naturalIdTypes(HibernateDistributionLifecycleStateStore store) throws Exception {
        Field field = HibernateDistributionLifecycleStateStore.class.getDeclaredField("naturalIdTypes");
        field.setAccessible(true);
        return (Map<Class<?>, Class<?>>) field.get(store);
    }

    @Test
    public void givenFreshStore_whenManyThreadsLookUpUnknownDistributionsAtOnce_thenNoneFail() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try (HibernateDistributionLifecycleStateStore store = openStore()) {
            Map<Class<?>, Class<?>> memo = naturalIdTypes(store);
            CyclicBarrier barrier = new CyclicBarrier(THREADS);
            List<Throwable> failures = new ArrayList<>();
            for (int round = 0; round < ROUNDS && failures.isEmpty(); round++) {
                // Each round behaves like the first lookups after start-up: nothing remembered yet, and every
                // distribution is new, so every lookup misses the state cache and asks the database
                memo.clear();
                List<Future<?>> futures = new ArrayList<>();
                for (int t = 0; t < THREADS; t++) {
                    String distribution = "https://example.org/distributions/" + UUID.randomUUID();
                    futures.add(pool.submit(() -> {
                        barrier.await(10, TimeUnit.SECONDS);
                        return store.getLifecycleState(distribution);
                    }));
                }
                for (Future<?> future : futures) {
                    try {
                        future.get(30, TimeUnit.SECONDS);
                    } catch (java.util.concurrent.ExecutionException e) {
                        failures.add(e.getCause());
                    }
                }
            }
            Assert.assertTrue(failures.isEmpty(), "Concurrent lookups failed: " + failures);
        } finally {
            pool.shutdownNow();
        }
    }
}
