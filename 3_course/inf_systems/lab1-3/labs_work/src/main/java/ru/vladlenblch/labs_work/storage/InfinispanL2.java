package ru.vladlenblch.labs_work.storage;

import org.eclipse.persistence.config.SessionCustomizer;
import org.eclipse.persistence.internal.identitymaps.CacheKey;
import org.eclipse.persistence.sessions.Session;
import org.eclipse.persistence.sessions.SessionEvent;
import org.eclipse.persistence.sessions.SessionEventAdapter;
import org.infinispan.Cache;
import org.infinispan.configuration.cache.ConfigurationBuilder;
import org.infinispan.configuration.global.GlobalConfigurationBuilder;
import org.infinispan.configuration.global.ShutdownHookBehavior;
import org.infinispan.manager.DefaultCacheManager;
import ru.vladlenblch.labs_work.model.Coordinates;
import ru.vladlenblch.labs_work.model.Location;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

public class InfinispanL2 implements SessionCustomizer {
    static final String KEY = InfinispanL2.class.getName();
    private static final Class<?>[] ENTITIES = {Coordinates.class, Location.class};

    private final AtomicInteger regionNumber = new AtomicInteger();
    private final LongAdder hits = new LongAdder();
    private final LongAdder misses = new LongAdder();
    private DefaultCacheManager manager;

    @Override
    public void customize(Session session) {
        session.setProperty(KEY, this);
        for (Class<?> entity : ENTITIES) {
            var policy = session.getDescriptor(entity).getCachePolicy();
            policy.setIdentityMapClass(InfinispanIdentityMap.class);
            policy.setIdentityMapSize(1000);
        }
        session.getEventManager().addListener(new SessionEventAdapter() {
            @Override
            public void postLogin(SessionEvent event) {
                for (Class<?> entity : ENTITIES) {
                    session.getIdentityMapAccessor().initializeIdentityMap(entity);
                }
            }

            @Override
            public void postLogout(SessionEvent event) {
                if (manager != null) manager.stop();
            }
        });
    }

    synchronized Cache<Object, CacheKey> createRegion(String entity) {
        if (manager == null) {
            var config = new GlobalConfigurationBuilder();
            config.shutdown().hookBehavior(ShutdownHookBehavior.DONT_REGISTER);
            manager = new DefaultCacheManager(config.build());
        }
        var region = new ConfigurationBuilder().simpleCache(true);
        region.encoding().mediaType("application/x-java-object");
        return manager.createCache(entity + "-" + regionNumber.incrementAndGet(), region.build());
    }

    void recordLookup(boolean hit) {
        (hit ? hits : misses).increment();
    }

    Totals statistics() {
        return new Totals(hits.sum(), misses.sum());
    }

    record Totals(long hits, long misses) { }
}
