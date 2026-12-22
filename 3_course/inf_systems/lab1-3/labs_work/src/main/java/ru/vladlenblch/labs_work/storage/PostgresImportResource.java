package ru.vladlenblch.labs_work.storage;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.json.JsonArray;
import org.postgresql.xa.PGXADataSource;
import ru.vladlenblch.labs_work.service.ImportWriter;

import javax.sql.XAConnection;
import javax.transaction.xa.XAException;
import javax.transaction.xa.XAResource;
import javax.transaction.xa.Xid;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;

@ApplicationScoped
public class PostgresImportResource {
    private static final System.Logger LOG = System.getLogger(PostgresImportResource.class.getName());
    private final PGXADataSource dataSource = new PGXADataSource();
    @Inject private ImportWriter writer;

    public PostgresImportResource() {
        dataSource.setURL(System.getenv().getOrDefault("STUDS_DB_URL", "jdbc:postgresql://pg:5432/studs"));
        dataSource.setUser(System.getenv().getOrDefault("STUDS_DB_USER", "s466468"));
        dataSource.setPassword(System.getenv("STUDS_DB_PASSWORD"));
        dataSource.setConnectTimeout(3);
        dataSource.setSocketTimeout(10);
    }

    public void prepare(String objectKey, JsonArray rows, long operationId) {
        Xid xid = new ImportXid(objectKey);
        XAConnection xa = open();
        try {
            XAResource resource = xa.getXAResource();
            try (Connection connection = xa.getConnection()) {
                connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                resource.start(xid, XAResource.TMNOFLAGS);
                try {
                    writer.write(connection, rows, operationId);
                } catch (SQLException | RuntimeException e) {
                    try {
                        resource.end(xid, XAResource.TMFAIL);
                        resource.rollback(xid);
                    } catch (XAException rollbackError) {
                        e.addSuppressed(rollbackError);
                    }
                    if (e.getCause() instanceof SQLException) throw databaseError(e);
                    throw e;
                }
                resource.end(xid, XAResource.TMSUCCESS);
                if (resource.prepare(xid) != XAResource.XA_OK)
                    throw new XAException("PostgreSQL не подтвердил подготовку импорта");
            }
        } catch (SQLException | XAException e) {
            throw databaseError(e);
        } finally {
            close(xa);
        }
    }

    public void commit(String objectKey) {
        XAConnection xa = open();
        try {
            xa.getXAResource().commit(new ImportXid(objectKey), false);
        } catch (SQLException | XAException e) {
            throw databaseError(e);
        } finally {
            close(xa);
        }
    }

    public void rollback(String objectKey) {
        XAConnection xa = open();
        try {
            xa.getXAResource().rollback(new ImportXid(objectKey));
        } catch (SQLException | XAException e) {
            if (e instanceof XAException error && error.errorCode == XAException.XAER_NOTA) return;
            throw databaseError(e);
        } finally {
            close(xa);
        }
    }

    private IllegalStateException databaseError(Exception cause) {
        return new IllegalStateException("Ошибка записи в PostgreSQL", cause);
    }

    private XAConnection open() {
        try {
            return dataSource.getXAConnection();
        } catch (SQLException e) {
            throw databaseError(e);
        }
    }

    private void close(XAConnection connection) {
        try {
            connection.close();
        } catch (SQLException e) {
            LOG.log(System.Logger.Level.WARNING, "Не удалось закрыть XA-соединение", e);
        }
    }

    private record ImportXid(String objectKey) implements Xid {
        @Override public int getFormatId() { return 466468; }
        @Override public byte[] getGlobalTransactionId() { return objectKey.getBytes(StandardCharsets.UTF_8); }
        @Override public byte[] getBranchQualifier() { return new byte[]{1}; }
    }
}
