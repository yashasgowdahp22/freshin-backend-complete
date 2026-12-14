package com.freshin.backend.entity;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.TimeZone;

import org.hibernate.type.descriptor.ValueBinder;
import org.hibernate.type.descriptor.ValueExtractor;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.JavaType;
import org.hibernate.type.descriptor.jdbc.BasicBinder;
import org.hibernate.type.descriptor.jdbc.BasicExtractor;
import org.hibernate.type.descriptor.jdbc.TimestampJdbcType;

/**
 * Persists payment-related {@link LocalDateTime} columns as UTC timestamps regardless of JVM default timezone.
 */
public class UtcTimestampJdbcType extends TimestampJdbcType {

    private static final TimeZone UTC_TIME_ZONE = TimeZone.getTimeZone(ZoneOffset.UTC);

    @Override
    public <X> ValueBinder<X> getBinder(JavaType<X> javaType) {
        return new BasicBinder<>(javaType, this) {
            @Override
            protected void doBind(PreparedStatement st, X value, int index, WrapperOptions options) throws SQLException {
                LocalDateTime utcDateTime = getJavaType().unwrap(value, LocalDateTime.class, options);
                Timestamp ts = Timestamp.from(utcDateTime.toInstant(ZoneOffset.UTC));
                st.setTimestamp(index, ts, Calendar.getInstance(UTC_TIME_ZONE));
            }

            @Override
            protected void doBind(CallableStatement st, X value, String name, WrapperOptions options) throws SQLException {
                LocalDateTime utcDateTime = getJavaType().unwrap(value, LocalDateTime.class, options);
                Timestamp ts = Timestamp.from(utcDateTime.toInstant(ZoneOffset.UTC));
                st.setTimestamp(name, ts, Calendar.getInstance(UTC_TIME_ZONE));
            }
        };
    }

    @Override
    public <X> ValueExtractor<X> getExtractor(JavaType<X> javaType) {
        return new BasicExtractor<>(javaType, this) {
            @Override
            protected X doExtract(ResultSet rs, int paramIndex, WrapperOptions options) throws SQLException {
                return wrapTimestamp(rs.getTimestamp(paramIndex, Calendar.getInstance(UTC_TIME_ZONE)), options);
            }

            @Override
            protected X doExtract(CallableStatement statement, int index, WrapperOptions options) throws SQLException {
                return wrapTimestamp(statement.getTimestamp(index, Calendar.getInstance(UTC_TIME_ZONE)), options);
            }

            @Override
            protected X doExtract(CallableStatement statement, String name, WrapperOptions options) throws SQLException {
                return wrapTimestamp(statement.getTimestamp(name, Calendar.getInstance(UTC_TIME_ZONE)), options);
            }

            private X wrapTimestamp(Timestamp ts, WrapperOptions options) {
                if (ts == null) {
                    return null;
                }
                LocalDateTime utcDateTime = LocalDateTime.ofInstant(ts.toInstant(), ZoneOffset.UTC);
                return getJavaType().wrap(utcDateTime, options);
            }
        };
    }
}
