# Smart Cache - Storage Libraries - Change Log

# 0.18.0

- RDF improvements:
    - Moved `DatasetGraphLabelled` out of SC-Core Data Security Plugin API and into this module
        - Various method signatures were changed to avoid any code dependency on SC-Core
    - More code from RDF-ABAC and SC-Graph generalised and relocated to this module:
        - `AllNamedGraphs` helper utility relocated from RDF-ABAC
        - `ScanFilterableView` and `ScanFilterQueryEngine` relocated from RDF-ABAC
        - `UnionGraphQueryEngine` relocated from RDF-ABAC

# 0.17.0

- Hibernate improvements:
    - Added pagination support to the helper methods in `AbstactHibernateStorage` allowing derived storage to easily
      iterate/page over results from entity selection/named queries
- RDF improvements:
    - `DatasetGraphFilteredUnionView` now applies configured visible graphs to all code paths removing the need for
      additional filtering as previously some code paths could return data from other graphs in the wrapped
      `DatasetGraph`
- Build improvements:
    - MongoDB upgraded to 5.16.0
    - MongoJack upgraded to 6.0.1
    - Postgres upgraded to 42.7.15
    - RocksDB upgraded to 11.14.0

# 0.16.1
- Dependency update: SC Core v1.21.1 (Jena v6.3.0)

# 0.16.0

- Distribution State Hibernate improvements:
    - Added support for new `DistributionLifecycleStateStore` methods introduced by SC-Core 1.11.0 release
- Build improvements:
    - Upgraded Flyway to 13.12.1
    - Upgraded OpenTelemetry Semantic Conventions to 1.45.0
    - Upgraded Smart Caches Core to 1.11.0

# 0.15.3

- RocksDB improvements:
    - Restore is now refused with an `ActiveTransactionsException` if transactions are still open, leaving the database
      open and intact rather than closing it beneath live transactions
    - Calls to `begin*()` fail with a `RestoreException` while a restore is in progress
- Build improvements:
    - Flyway upgraded to 13.11.1
    - Hibernate upgraded to 7.4.14.Final
    - Jackson 3 upgraded to 3.2.4
    - MongoDB upgraded to 5.14.0
    - RocksDB upgraded to 11.8.1
    - Smart Caches Core upgraded to 1.10.1
    - Now uses shared Core SonarQube suppressions

# 0.15.2

- Build improvements:
    - Upgraded Central Publishing plugin to fix incompatibility with Maven 3.10.x that could prevent release to Maven
      Central
    - Apache Commons Codec upgraded to 1.23.0
    - Flyway upgraded to 13.10.0
    - H2 upgraded to 2.5.252
    - Hibernate upgraded to 7.4.13.Final
    - MongoDB upgraded to 5.13.0
    - Postgres upgraded to 42.7.14
    - RocksDB upgraded to 11.1.1
    - Smart Caches Core upgraded to 1.8.0

# 0.15.1

- Build improvements:
  - Performance improvements - use Rocks DB untracked puts

# 0.15.0

- New `rdf` module
    - Added a new `rdf` module which will act as the home for common RDF storage related code
    - Contains a single class `DatasetGraphFilteredUnionView` which extends the standard Apache Jena
      `DatasetGraphFilteredView` with improved union graph handling
- Build improvements:
    - Flyway upgraded to 13.8.0
    - H2 upgraded to 2.5.250
    - Hibernate upgraded to 7.4.10.Final
    - Hypersistence Utils upgraded to 3.16.0
    - Jackson 3 upgraded to 3.2.3
    - Jakarta XML Bind upgraded to 4.0.4
    - MongoDB upgraded to 5.12.0
    - OpenTelemetry Semantic Conventions upgraded to 1.44.0
    - Smart Caches Core upgraded to 1.7.0
    - Various build and test dependencies upgraded to latest available

# 0.14.1

- Distribution State Hibernate improvements:
    - Removed defunct `flush()` method that SC-Core removed
    - Fixed a bug with adding `IngestStatus` that could cause bad statuses to be held in the read path cache even if
      no write occurred
- Build improvements:
    - Flyway upgraded to 13.4.0
    - Hibernate upgraded to 7.4.7.Final
    - Hypersistence Utils upgraded to 3.15.5
    - Jackson upgraded to 3.2.2
    - MongoDB upgraded to 5.11.0
    - Smart Caches Core upgraded to 1.4.0

# 0.14.0

- Distribution State Hibernate improvements:
    - Updated database structure to support new `DistributionLifecycleStateStore` methods in Smart Caches Core 1.2.0
- Build improvements:
    - Apache Commons Codec upgraded to 1.22.1
    - Flyway upgraded to 13.2.0
    - MongoDB upgraded to 5.9.2
    - Smart Caches Core upgraded to 1.2.0
    - Various build and test dependencies upgraded to latest available

# 0.13.1
- Build improvements:
  - Stop publishing irrelevant modules to Maven Central
  - Dependency updates

# 0.13.0

- RocksDB improvements
    - Added `rocksdb.disk.usage` gauge to report current disk usage per RocksDB storage instance
    - Fixed a bug where `rocksdb.transactions.active` gauge could incorrectly report negative active transactions
- New `distribution-state-hibernate` module
    - Provides a `HibernateDistributionLifecycleStateStore` implementation which is a Hibernate backed implementation of
      the `DistributionLifecycleStateStore` interface from Smart Caches Core
- Build improvements:
    - Upgraded Flyway to 12.9.0
    - Upgraded Hibernate to 7.4.3.Final
    - Upgraded Smart Caches Core to 0.40.3

# 0.12.0

- RocksDB improvements:
    - Standardised open code for constructor vs reopen after a `restore()`
    - Improved `createDefaultOptions()` to set some additional memory usage related settings to help reduce total memory
      and disk usage
    - Ensures that Column Family related options are correctly populated into `ColumnFamilyOptions` so they are honoured
    - Enabled OpenTelemetry metrics for RocksDB storage including:
        - Counters for transactions
        - Gauges for memory usage
        - Counters for RocksDB internal statistics
    - Fixed JNI memory leak relating to use of read and write options
    - Option to create read-only transactions with lower memory footprints
- Label Store improvements:
    - Some RocksDB operations use read-only transactions when appropriate
- Build improvements:
    - Upgraded Smart Caches Core to 0.40.2
    
# 0.11.5

- RocksDB improvements:
    - Improve read-only transactions

# 0.11.4

- RocksDB improvements:
  - Addressing memory leaks
  - Performance improvements

# 0.11.3

- RocksDB improvements:
    - Minor fixes to logging messages
- Build improvements:
    - Upgraded Flyway to 12.7.0
    - Upgraded Hibernate to 7.4.0.Final
    - Upgraded Jackson to 3.1.4
    - Upgraded MongoDB to 5.8.0
    - Upgraded Smart Caches Core to 0.40.0
    - Various build and test dependencies updated to latest available

# 0.11.2
- Build improvements:
  - updating dependencies

# 0.11.1

- RocksDB improvements:
    - Fixed two backup/restore edge case bugs related to use of `RocksDBCounter` that could result in out of sync
      counter values and spurious warnings in the logs

# 0.11.0

- Core API improvements:
    - Introduced new `BackupRestoreCapable` and `CompactCapable` interfaces (plus related config and status classes) to
      provide storage agnostic backup/restore and compaction APIs
- RocksDB improvements:
    - Configure default RocksDB options with the RocksDB recommended settings for basic tuning, derived storage
      implementations can further customise for specific use cases/tuning
    - Added support for backup/restore and compaction of RocksDB storage into `AbstactRocksStorage`
- Build improvements:
    - Apache Commons Codec upgraded to 1.22.0
    - Flyway upgraded to 12.4.0
    - Hibernate upgraded to 7.3.2.Final
    - Jackson upgraded to 3.1.2
    - MongoDB upgraded to 5.6.5
    - RocksDB upgraded to 10.10.1.1

# 0.10.3
- Build improvements:
  - Update dependencies

# 0.10.2

- Build improvements:
    - Flyway coordinates changed to OSS coordinates
    - Smart Caches Core upgraded to 0.36.2
    - Reduced some test flakiness

# 0.10.1

This is the first open source release of these libraries.

- Build improvements:
    - License updated to Apache 2.0
    - POM metadata updated for open source release to Maven Central
    - Added Maven GPG plugin to sign artifacts
    - Enabled `telicent-oss` profile for builds to allow publishing to Maven Central

# 0.10.0

- RocksDB improvements:
    - `AbstractRocksDBStorage` improvements:
        - `close()` now actively persists any created counters in case they have been used in a non-transactional
          manner.
        - Added `getDefaultHandle()` method for obtaining the default column family handle.
        - Added `dropColumnFamily()` method for dropping column families.
        - Improved various aspects of error messages and error handling.
        - Added some basic diagnostic logging
    - Transaction improvements:
        - Added `beginNested()` methods to `AbstractRocksDBStorage` that allows creating "nested" transactions from an
          application perspective that share a single longer lived RocksDB transaction such that all reads/writes that
          occur against the database in the context of the transaction are atomic from an application perspective.
        - Added `isEmpty()` method to `TransactionContext` to determine whether a given column family contains any data
        - Added `isActive()` method to `TransactionContext` to check whether a transaction is still active i.e. not
          committed/closed
        - Added `forEach()` method to `TransactionContext` to allow full iteration and processing of a column family,
          intended primarily for one-off expensive operations like data migration
        - Added `iterator()` method to `TransactionContext` to allow full iterator access to a column family
    - Label Store improvements:
        - Column Family handle names are now protected constants meaning storage derived from the `RocksDBLabelsStore`
          can access and manipulate those column handles where needed
- Build improvements:
    - Upgraded Flyway to 12.1.0
    - Upgraded Hibernate to 7.2.7.Final
    - Upgraded RocksDB to 10.5.1
    - Various build and test dependencies updated to latest available

# 0.9.1

- Build improvements:
    - Addressing CVE-2026-1605 (Jetty)

# 0.9.0

- Hibernate improvements:
    - Hibernate Hikari Connection Pool is now provided as a dependency by default so will automatically be used if
      persistence.xml includes any hibernate.hikari.* properties
- Build improvements:
    - **BREAKING** Minimum Java version is now 21
    - Added Hibernate Hikari Connection Pool
    - Upgraded Flyway to 12.0.3
    - Upgraded Jackson 3 to 3.1.0
    - Upgraded Hibernate to 7.2.6.Final
    - Upgraded Hypersistence Utils to 3.15.2
    - Upgraded MongoDB to 5.6.4
    - Upgraded Postgres to 42.7.10
    - Upgraded Smart Caches Core to 0.36.1

# 0.8.0

- Label store improvements:
    - Provided a thread-safe `DigestHelper` for use in label store implementations which need to compute digests of
      labels to ensure they can do so safely
    - Existing implementations updated to use this
- Build improvements:
    - Upgraded Apache Commons Codec to 1.21.0
    - Upgraded Flyway to 12.0.0
    - Upgraded Hibernate to 7.2.3.Final
    - Upgraded Hypersistence Utils to 3.15.1
    - Upgraded MongoDB to 5.6.3
    - Upgraded MongoJack to 5.1.0
    - Upgraded Smart Caches Core to 0.35.0
    - Added additional benchmarks around digest computation

# 0.7.0

- Hibernate improvements:
    - `DatabaseConfiguration` can now optionally specify the full JDBC URL to use via new configuration variable
      `DATABASE_JDBC_URL` which may be the preferred way to configure it in some circumstances.
        - **BREAKING CHANGE** Previously insufficient configuration would cause a NPE, callers should instead use the
          new `isValid()` method to test whether it is sufficiently populated
        - Related helpers like `PostgresConfiguration.prepareConnectionProperties()` may instead now throw
          `IllegalArgumentException` if passed invalid configuration
- Build improvements:
    - Upgraded Apache Commons Codec to 1.20.0
    - Upgraded Flyway to 11.20.2
    - Upgraded Hibernate to 7.2.1.Final
    - Upgraded Postgres to 42.7.9

# 0.6.1

- Hibernate improvements:
    - Fixed a version misalignment between Hibernate and Hypersistence Utils dependencies that caused
      `@Type(JsonType.class)` typed entity fields to trigger Hibernate errors after upgrading to `0.6.0`
    - Added additional unit test coverage for JSON typed fields to ensure that this misalignment cannot get silently
      reintroduced in future
- Build improvements:
    - Realigned Hypersistence Utils to Hibernate 7.1 target

# 0.6.0

- Hibernate improvements:
    - Added optional Flyway schema migration support by overriding the `configureFlyway()` method in storage
      implementations derived from `AbstractHibernateStorage`
- New `DictionaryLabelsStore` and `LabelStores` APIs in the `common` module along with caching decorator implementations
- New `rocksdb` module provides `AbstractRocksDBStorage` and associated helper classes to abstract some of the low level
  details of RocksDB storage implementations
- New `label-stores` parent module with various concrete implementation submodules:
    - `label-store-hibernate` for Hibernate backed implementation
    - `label-store-mongodb` for MongoDB backed implementation
    - `label-store-rocksdb` for RocksDB backed implementation
    - `label-store-alternates` for other experimental implementations
    - Plus `label-store-benchmarks` module for JMH benchmarking of implementations
- Build improvements:
    - Upgraded Hibernate to 7.1.10.Final
    - Upgraded Smart Caches Core to 0.32.1
    - Added new Flyway 11.20.1 dependency
    - Added new RocksDB 10.2.1 dependency
    - Added new JMH 1.37 dependency
    - Various build and test dependencies upgraded to latest available 

# 0.5.2

- Build improvements
    - Upgraded Hibernate to 7.1.8.Final
    - Upgraded Hypersistence Utils to 3.12.0
    - Upgraded Smart Caches Core to 0.31.1

# 0.5.1

- Updated README to properly reflect improvements to Mongo support that were added back in 0.4.0
- Build improvements:
    - Upgraded Hibernate to 7.1.3.Final
    - Upgraded MongoDB to 5.6.1
    - Upgraded Smart Caches Core to 0.30.1
    - Various build and test dependencies upgraded to latest available

# 0.5.0

- Build improvements:
    - Upgraded Hibernate to 7.1.1.Final
    - Upgraded HyPersistence Utils to 3.11.0 and Hibernate 7 target
    - Upgraded MongoDB to 5.6.0
    - Upgraded Mongojack to 5.0.3
    - Upgraded Postgres to 42.7.8
    - Upgraded Smart Caches Core to 0.29.6
        - Removed dependency properties that were unnecessarily duplicated those inherited from Smart Caches Core

# 0.4.1

- Mongo Configuration improvements:
    - Wraps low-level exceptions from parsing invalid `MONGO_URL` into a more informative error 

# 0.4.0

- Mongo Configuration improvements:
    - Logs more information about detected and applied configuration
    - If `authSource` is specified in `MONGO_URL` use that in preference to default unless `MONGO_AUTH_DATABASE` is
      explicitly configured, log a warning if these two values are mismatched
    - If user credentials are specified in `MONGO_URL` use those unless `MONGO_USER` and `MONGO_PASSWORD` are set, log a
      warning if the credentials are mismatched
    - If database is specified in `MONGO_URL` use that in preference to default unless `MONGO_DATABASE` is specified,
      log a warning if the credentials are mismatched.
- Introduced `MongoTestCluster` interface in `tests` classifier of `mongodb` module
    - New `BasicMongoTestCluster` implementation for plain MongoDB cluster
    - New `SecureMongoTestCluster` for MongoDB cluster with authentication enabled
- Build improvements:
    - Upgraded Apache Commons IO to 2.19.0
    - Upgraded Hibernate to 6.6.13.Final
    - Upgraded Hypersistence Utils to 3.9.10
    - Upgraded MongoDB to 5.4.0
    - Upgraded Postgres to 42.7.5
    - Upgraded Smart Caches Core to 0.29.0

# 0.3.2

- Added `MongoConfiguration` class to `mongodb` module
- Added ability to supply default values to `DatabaseConfiguration.fromConfigurator()`

# 0.3.1

- Build improvements:
    - Upgrade Smart Cache Core Libraries to 0.26.1

# 0.3.0

- New `mongodb` module introduced

# 0.2.1

- Build and test improvements:
    - Fix test dependency incorrectly leaked to `compile` scope

# 0.2.0

- Add improved Javadoc to `AbstractHibernateStorage`
- **BREAKING** Renamed `beginInternal()` to `begin()` on AbstractHibernateStorage
- `ShortLivedTransactionContext` provides stronger guarantees around cleaning up transactional resources
- Build and test improvements:
    - Increased test coverage significantly 
    - Upgraded Smart Caches Core Libraries to 0.25.2

# 0.1.2

- Use correct private workflow
 
# 0.1.1

- Setup GitHub Workflows to get automated releases working correctly

# 0.1.0

- Initial release of `hibernate` module with initial `AbstractHibernateStorage` and `TransactionContext` APIs
