package org.itech.labSampleTracker.testsupport;

import java.sql.Connection;
import java.sql.DriverManager;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;

/** Schéma sample_tracker créé par le changelog Liquibase dans une base PostgreSQL de test. */
public final class PostgresSchema {

	private PostgresSchema() {
	}

	public static NamedParameterJdbcTemplate create(PostgreSQLContainer<?> pg) throws Exception {
		try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())) {
			c.createStatement().execute("CREATE SCHEMA sample_tracker");
		}
		String url = pg.getJdbcUrl() + "&currentSchema=sample_tracker";
		try (Connection c = DriverManager.getConnection(url, pg.getUsername(), pg.getPassword())) {
			Database db = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c));
			db.setDefaultSchemaName("sample_tracker");
			new Liquibase("db/changelog/master.xml", new ClassLoaderResourceAccessor(), db).update("");
		}
		return new NamedParameterJdbcTemplate(new DriverManagerDataSource(url, pg.getUsername(), pg.getPassword()));
	}
}
