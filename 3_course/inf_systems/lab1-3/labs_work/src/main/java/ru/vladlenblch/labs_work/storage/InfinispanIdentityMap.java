package ru.vladlenblch.labs_work.storage;

import org.eclipse.persistence.descriptors.ClassDescriptor;
import org.eclipse.persistence.internal.identitymaps.CacheKey;
import org.eclipse.persistence.internal.identitymaps.SoftCacheWeakIdentityMap;
import org.eclipse.persistence.internal.sessions.AbstractSession;
import org.infinispan.Cache;

public class InfinispanIdentityMap extends SoftCacheWeakIdentityMap {
    private final InfinispanL2 cache;

    public InfinispanIdentityMap(int size, ClassDescriptor descriptor, AbstractSession session, boolean isolated) {
        super(size, descriptor, session, isolated);
        if (session.isServerSession() && !isolated) {
            cache = (InfinispanL2) session.getProperty(InfinispanL2.KEY);
            setCacheKeys(cache.createRegion(descriptor.getJavaClassName()));
        } else {
            cache = null;
        }
    }

    @Override
    public CacheKey getCacheKey(Object key, boolean forMerge) {
        CacheKey cached = super.getCacheKey(key, forMerge);
        if (!forMerge && cacheKeys instanceof Cache<?, ?>) {
            cache.recordLookup(cached != null && cached.getObject() != null
                    && !getDescriptor().getCacheInvalidationPolicy().isInvalidated(cached));
        }
        return cached;
    }
}
