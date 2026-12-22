package ru.vladlenblch.labs_work.storage;

import jakarta.annotation.Priority;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.eclipse.persistence.jpa.JpaEntityManager;

import java.util.logging.Logger;

@Interceptor
@LogCacheStats
@Priority(Interceptor.Priority.APPLICATION)
public class CacheStatsInterceptor {
    private static final Logger LOGGER = Logger.getLogger(CacheStatsInterceptor.class.getName());

    @PersistenceContext(unitName = "studs")
    private EntityManager em;

    @AroundInvoke
    public Object logStats(InvocationContext invocation) throws Exception {
        Object result = invocation.proceed();
        if (Boolean.getBoolean("labs.cache.log")) {
            var session = em.unwrap(JpaEntityManager.class).getServerSession();
            var cache = (InfinispanL2) session.getProperty(InfinispanL2.KEY);
            var stats = cache.statistics();
            LOGGER.info(() -> "JPA L2 " + invocation.getMethod().getName()
                    + " hits=" + stats.hits() + " misses=" + stats.misses());
        }
        return result;
    }
}
