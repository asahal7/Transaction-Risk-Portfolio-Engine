package db;

import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;

/**
 * Builds a {@link DataSource} from environment variables, falling back to
 * the defaults used by docker-compose.yml for local development.
 */
public final class Database {

    private Database() {
    }

    public static DataSource createDataSource() {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setServerNames(new String[]{env("DB_HOST", "localhost")});
        dataSource.setPortNumbers(new int[]{Integer.parseInt(env("DB_PORT", "5433"))});
        dataSource.setDatabaseName(env("DB_NAME", "portfolio"));
        dataSource.setUser(env("DB_USER", "portfolio"));
        dataSource.setPassword(env("DB_PASSWORD", "portfolio"));
        return dataSource;
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return (value == null || value.isEmpty()) ? fallback : value;
    }
}
