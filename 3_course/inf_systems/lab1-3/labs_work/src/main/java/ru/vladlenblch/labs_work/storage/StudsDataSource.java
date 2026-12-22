package ru.vladlenblch.labs_work.storage;

import com.zaxxer.hikari.HikariDataSource;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class StudsDataSource extends HikariDataSource {
    private static final Set<StudsDataSource> SOURCES = ConcurrentHashMap.newKeySet();

    public StudsDataSource() {
        setDriverClassName("org.postgresql.Driver");
        setPoolName("studs-hikari");
        setMaximumPoolSize(5);
        setMinimumIdle(1);
        setConnectionTimeout(3000);
        setMaxLifetime(1_800_000);
        setTransactionIsolation("TRANSACTION_READ_COMMITTED");
        SOURCES.add(this);
    }

    public void setUrl(String url) {
        setJdbcUrl(System.getenv().getOrDefault("STUDS_DB_URL", url));
    }

    public void setUser(String user) {
        setUsername(System.getenv().getOrDefault("STUDS_DB_USER", user));
    }

    static void closePools() {
        SOURCES.forEach(StudsDataSource::close);
        SOURCES.clear();
    }
}
