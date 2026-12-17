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

import io.telicent.smart.cache.distribution.lifecycle.DistributionLifecycleState;
import io.telicent.smart.cache.distribution.lifecycle.Util;
import io.telicent.smart.cache.storage.hibernate.configuration.DatabaseConfiguration;
import io.telicent.smart.cache.storage.hibernate.configuration.h2.H2Configuration;
import org.hibernate.SessionEventListener;
import org.hibernate.cfg.AvailableSettings;
import org.testng.Assert;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Verifies that looking up a recently used distribution state is answered from the cache without touching the database
 */
public class TestHibernateDistributionLifecycleStateCache {

    private static final String DISTRIBUTION = "https://example.org/distributions/1";
    private static final AtomicInteger DATABASES = new AtomicInteger();
    private static final AtomicInteger SESSIONS = new AtomicInteger();

    private String database;

    /**
     * Hibernate creates one of these for every session it opens
     */
    public static final class SessionCounter implements SessionEventListener {
        public SessionCounter() {
            SESSIONS.incrementAndGet();
        }
    }

    @BeforeMethod
    public void setup() {
        this.database = "state-cache-" + DATABASES.incrementAndGet();
    }

    private HibernateDistributionLifecycleStateStore openStore() {
        Properties props = H2Configuration.prepareInMemoryConnectionProperties(
                DatabaseConfiguration.builder().hostname("localhost").database(this.database).build());
        props.put(AvailableSettings.AUTO_SESSION_EVENTS_LISTENER, SessionCounter.class.getName());
        return new HibernateDistributionLifecycleStateStore(props);
    }

    private static void transition(HibernateDistributionLifecycleStateStore store, DistributionLifecycleState from,
                                   DistributionLifecycleState to) {
        store.add(Util.action(UUID.randomUUID(), DISTRIBUTION, from, to));
    }

    private static int sessionsUsedBy(Runnable action) {
        int before = SESSIONS.get();
        action.run();
        return SESSIONS.get() - before;
    }

    @Test
    public void givenStateJustStored_whenGettingState_thenNoSessionOpened() {
        try (HibernateDistributionLifecycleStateStore store = openStore()) {
            transition(store, DistributionLifecycleState.Unregistered, DistributionLifecycleState.Registered);

            int sessions = sessionsUsedBy(() -> Assert.assertEquals(store.getLifecycleState(DISTRIBUTION),
                                                                    DistributionLifecycleState.Registered));

            Assert.assertEquals(sessions, 0);
        }
    }

    @Test
    public void givenStateOnlyInDatabase_whenGettingStateRepeatedly_thenOnlyFirstCallOpensSession() {
        try (HibernateDistributionLifecycleStateStore writer = openStore();
             HibernateDistributionLifecycleStateStore reader = openStore()) {
            transition(writer, DistributionLifecycleState.Unregistered, DistributionLifecycleState.Registered);

            Runnable lookup = () -> Assert.assertEquals(reader.getLifecycleState(DISTRIBUTION),
                                                        DistributionLifecycleState.Registered);

            Assert.assertEquals(sessionsUsedBy(lookup), 1);
            Assert.assertEquals(sessionsUsedBy(lookup), 0);
        }
    }

    @Test
    public void givenCachedState_whenStateChanges_thenNewStateReturned() {
        try (HibernateDistributionLifecycleStateStore store = openStore()) {
            transition(store, DistributionLifecycleState.Unregistered, DistributionLifecycleState.Registered);
            Assert.assertEquals(store.getLifecycleState(DISTRIBUTION), DistributionLifecycleState.Registered);

            transition(store, DistributionLifecycleState.Registered, DistributionLifecycleState.Active);

            Assert.assertEquals(store.getLifecycleState(DISTRIBUTION), DistributionLifecycleState.Active);
        }
    }

    @Test
    public void givenUnknownDistribution_whenRegisteredByAnotherStore_thenVisibleImmediately() {
        try (HibernateDistributionLifecycleStateStore writer = openStore();
             HibernateDistributionLifecycleStateStore reader = openStore()) {
            // Unregistered must never be cached, otherwise a registration made elsewhere would be missed
            Assert.assertEquals(reader.getLifecycleState(DISTRIBUTION), DistributionLifecycleState.Unregistered);

            transition(writer, DistributionLifecycleState.Unregistered, DistributionLifecycleState.Registered);

            Assert.assertEquals(reader.getLifecycleState(DISTRIBUTION), DistributionLifecycleState.Registered);
        }
    }

    @Test
    public void givenCachedState_whenStoreCleared_thenUnregistered() {
        try (HibernateDistributionLifecycleStateStore store = openStore()) {
            transition(store, DistributionLifecycleState.Unregistered, DistributionLifecycleState.Registered);

            store.clear();

            Assert.assertEquals(store.getLifecycleState(DISTRIBUTION), DistributionLifecycleState.Unregistered);
        }
    }

    @Test(expectedExceptions = IllegalStateException.class)
    public void givenCachedState_whenGettingStateFromClosedStore_thenIllegalState() {
        HibernateDistributionLifecycleStateStore store = openStore();
        transition(store, DistributionLifecycleState.Unregistered, DistributionLifecycleState.Registered);
        store.close();

        store.getLifecycleState(DISTRIBUTION);
    }
}
