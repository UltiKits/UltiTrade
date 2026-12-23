package com.ultikits.plugins.trade.testsupport;

import com.mysql.cj.jdbc.MysqlDataSource;
import com.ultikits.ultitools.abstracts.data.BaseDataEntity;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.data.mysql.MysqlDataOperator;
import com.ultikits.ultitools.manager.DataSourceTransactionManager;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.abort;

/**
 * Test support: a fresh database on the MySQL server {@code ULTITRADE_TEST_MYSQL_URL} names, dropped on close.
 * Without that variable the test is skipped, except in CI, where it fails.
 */
public final class MysqlTestDatabase implements AutoCloseable {

    private final String name = "ultitrade_" + UUID.randomUUID().toString().replace("-", "");
    private final MysqlDataSource server = new MysqlDataSource();
    private final MysqlDataSource database = new MysqlDataSource();

    public MysqlTestDatabase() throws SQLException {
        String url = System.getenv("ULTITRADE_TEST_MYSQL_URL");
        if (url == null || url.isBlank()) {
            String missing = "ULTITRADE_TEST_MYSQL_URL names no MySQL server";
            if ("true".equals(System.getenv("CI"))) {
                fail(missing);
            }
            abort(missing);
        }
        server.setUrl(url);
        database.setUrl(url.replaceFirst("^(jdbc:mysql://[^/]+/)[^?]*", "$1" + name));
        execute("CREATE DATABASE " + name);
    }

    /** What one server opens: a new operator, wired as the framework's MySQL store wires it. */
    public <T extends BaseDataEntity<String>> DataOperator<T> openAs(Class<T> type) {
        MysqlDataOperator<T> operator = new MysqlDataOperator<>(database, type);
        operator.setTransactionManager(new DataSourceTransactionManager(database));
        return operator;
    }

    /** Another client of the same database, for example one that holds a lock. */
    public Connection connect() throws SQLException {
        return database.getConnection();
    }

    @Override
    public void close() throws SQLException {
        execute("DROP DATABASE " + name);
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = server.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
