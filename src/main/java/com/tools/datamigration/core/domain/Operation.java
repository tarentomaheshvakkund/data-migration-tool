package com.tools.datamigration.core.domain;

/**
 * The DML operation the migration engine should perform against
 * the target table for each CSV row.
 */
public enum Operation {

    /** Fails on duplicate primary key. Fast COPY path for PostgreSQL. */
    INSERT,

    /**
     * Insert or update on PK conflict.
     * PostgreSQL: COPY into temp then INSERT ON CONFLICT DO UPDATE.
     * Generic JDBC: INSERT ON CONFLICT (if supported) or merge strategy.
     */
    UPSERT,

    /**
     * Only updates rows that already exist (matched by primary key).
     * PostgreSQL: COPY into temp then UPDATE target WHERE pk matches.
     */
    UPDATE
}
