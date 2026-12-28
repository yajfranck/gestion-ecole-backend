package com.galactique.gestionecole.support;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/** Compte les instructions SQL préparées, par Hibernate comme par JDBC ; un lot d'écritures n'en prépare qu'une. */
public final class SqlStatementCounter implements BeanPostProcessor {
	private final AtomicInteger statements = new AtomicInteger();

	@FunctionalInterface
	public interface Action {
		void run() throws Exception;
	}

	public int count(Action action) throws Exception {
		int before = statements.get();
		action.run();
		return statements.get() - before;
	}

	@Override
	public Object postProcessAfterInitialization(Object bean, String name) {
		return bean instanceof DataSource source ? new DelegatingDataSource(source) {
			@Override
			public Connection getConnection() throws SQLException {
				return counted(super.getConnection());
			}
		} : bean;
	}

	private Connection counted(Connection connection) {
		return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Connection.class}, (proxy, method, args) -> {
			if (method.getName().equals("prepareStatement") || method.getName().equals("createStatement")) {
				statements.incrementAndGet();
			}
			try {
				return method.invoke(connection, args);
			} catch (InvocationTargetException exception) {
				throw exception.getCause();
			}
		});
	}
}
