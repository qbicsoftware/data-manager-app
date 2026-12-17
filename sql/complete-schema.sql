CREATE TABLE IF NOT EXISTS shedlock
(
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS sync_control
(
    job_name        VARCHAR(64) PRIMARY KEY,
    sync_offset     BIGINT UNSIGNED,
    updated_since   DATETIME(3) NOT NULL,
    last_success_at DATETIME(3) NOT NULL
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS remote_measurement_data
(
    measurement_id       VARCHAR(255) PRIMARY KEY,
    file_count           BIGINT UNSIGNED,
    file_types           TEXT,
    registration_at      DATETIME(3)     NOT NULL,
    total_filesize_bytes BIGINT UNSIGNED NOT NULL,
    updated_at           DATETIME(3)     NOT NULL,
    deleted              BOOLEAN         NOT NULL DEFAULT FALSE,
    last_sync_at         DATETIME(3)     NOT NULL,
    KEY (updated_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `acl_class`
(
    `id`            bigint(20) unsigned NOT NULL AUTO_INCREMENT,
    `class`         varchar(100)        NOT NULL,
    `class_id_type` varchar(100)        NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_acl_class` (`class`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `acl_sid`
(
    `id`        bigint(20) unsigned NOT NULL AUTO_INCREMENT,
    `principal` tinyint(1)          NOT NULL,
    `sid`       varchar(100)        NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `unique_acl_sid` (`sid`, `principal`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `acl_object_identity`
(
    `id`                 bigint(20) unsigned NOT NULL AUTO_INCREMENT,
    `object_id_class`    bigint(20) unsigned NOT NULL,
    `object_id_identity` varchar(36)         NOT NULL,
    `parent_object`      bigint(20) unsigned DEFAULT NULL,
    `owner_sid`          bigint(20) unsigned DEFAULT NULL,
    `entries_inheriting` tinyint(1)          NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_acl_object_identity` (`object_id_class`, `object_id_identity`),
    KEY `fk_acl_object_identity_parent` (`parent_object`),
    KEY `fk_acl_object_identity_owner` (`owner_sid`),
    CONSTRAINT `fk_acl_object_identity_class` FOREIGN KEY (`object_id_class`) REFERENCES `acl_class` (`id`),
    CONSTRAINT `fk_acl_object_identity_owner` FOREIGN KEY (`owner_sid`) REFERENCES `acl_sid` (`id`),
    CONSTRAINT `fk_acl_object_identity_parent` FOREIGN KEY (`parent_object`) REFERENCES `acl_object_identity` (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `acl_entry`
(
    `id`                  bigint(20) unsigned NOT NULL AUTO_INCREMENT,
    `acl_object_identity` bigint(20) unsigned NOT NULL,
    `ace_order`           int(11)             NOT NULL,
    `sid`                 bigint(20) unsigned NOT NULL,
    `mask`                int(10) unsigned    NOT NULL,
    `granting`            tinyint(1)          NOT NULL,
    `audit_success`       tinyint(1)          NOT NULL DEFAULT 1,
    `audit_failure`       tinyint(1)          NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `unique_acl_entry` (`acl_object_identity`, `ace_order`),
    KEY `fk_acl_entry_acl` (`sid`),
    CONSTRAINT `fk_acl_entry_acl` FOREIGN KEY (`sid`) REFERENCES `acl_sid` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_acl_entry_object` FOREIGN KEY (`acl_object_identity`) REFERENCES `acl_object_identity` (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `projects_datamanager`
(
    `projectId`                         varchar(255) NOT NULL,
    `grantLabel`                        varchar(255)  DEFAULT NULL,
    `grantId`                           varchar(255)  DEFAULT NULL,
    `lastModified`                      datetime(6)  NOT NULL,
    `principalInvestigatorEmailAddress` varchar(255)  DEFAULT NULL,
    `principalInvestigatorFullName`     varchar(255)  DEFAULT NULL,
    `principalInvestigatorOidc`         varchar(255)  DEFAULT NULL,
    `principalInvestigatorOidcIssuer`   varchar(255)  DEFAULT NULL,
    `projectCode`                       varchar(255)  DEFAULT NULL,
    `objective`                         varchar(2000) DEFAULT NULL,
    `projectTitle`                      varchar(255)  DEFAULT NULL,
    `projectManagerEmailAddress`        varchar(255)  DEFAULT NULL,
    `projectManagerFullName`            varchar(255)  DEFAULT NULL,
    `projectManagerOidc`                varchar(255)  DEFAULT NULL,
    `projectManagerOidcIssuer`          varchar(255)  DEFAULT NULL,
    `responsibePersonEmailAddress`      varchar(255)  DEFAULT NULL,
    `responsibePersonFullName`          varchar(255)  DEFAULT NULL,
    `responsiblePersonOidc`             varchar(255)  DEFAULT NULL,
    `responsiblePersonOidcIssuer`       varchar(255)  DEFAULT NULL,
    `version`                           int          NOT NULL,
    PRIMARY KEY (`projectId`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `experiments_datamanager`
(
    `id`               varchar(255) NOT NULL,
    `analyteIconName`  varchar(31)  NOT NULL DEFAULT 'default',
    `experimentName`   varchar(255)          DEFAULT NULL,
    `speciesIconName`  varchar(31)  NOT NULL DEFAULT 'default',
    `specimenIconName` varchar(31)  NOT NULL DEFAULT 'default',
    `project`          varchar(255)          DEFAULT NULL,
    `version`          varchar(255) NOT NULL,
    PRIMARY KEY (`id`),
    KEY `FKgfrw5hlq3iy6ntf32wy0e8hr` (`project`),
    CONSTRAINT `FKgfrw5hlq3iy6ntf32wy0e8hr` FOREIGN KEY (`project`) REFERENCES `projects_datamanager` (`projectId`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `experimental_group`
(
    `experimentalGroupId` bigint(20) NOT NULL AUTO_INCREMENT,
    `groupNumber`         int          DEFAULT NULL,
    `name`                varchar(255) DEFAULT NULL,
    `sampleSize`          int(11)    NOT NULL,
    `experimentId`        varchar(255) DEFAULT NULL,
    PRIMARY KEY (`experimentalGroupId`),
    KEY `FK25vvdiupupuwmehr3o97dh7fg` (`experimentId`),
    CONSTRAINT `FK25vvdiupupuwmehr3o97dh7fg` FOREIGN KEY (`experimentId`) REFERENCES `experiments_datamanager` (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `experimental_group_variableLevels`
(
    `experimental_group_experimentalGroupId` bigint(20) NOT NULL,
    `unit`                                   varchar(255) DEFAULT NULL,
    `value`                                  varchar(255) DEFAULT NULL,
    `variableName`                           varchar(255) DEFAULT NULL,
    KEY `FKm81bdrf3y2gcsnmhuhjjj3y9j` (`experimental_group_experimentalGroupId`),
    CONSTRAINT `FKm81bdrf3y2gcsnmhuhjjj3y9j` FOREIGN KEY (`experimental_group_experimentalGroupId`) REFERENCES `experimental_group` (`experimentalGroupId`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `experimental_variables`
(
    `variableId`   bigint(20) NOT NULL AUTO_INCREMENT,
    `name`         varchar(255) DEFAULT NULL,
    `experimentId` varchar(255) DEFAULT NULL,
    PRIMARY KEY (`variableId`),
    KEY `FK4flido9vdvf9uff0g0rngrvpw` (`experimentId`),
    CONSTRAINT `FK4flido9vdvf9uff0g0rngrvpw` FOREIGN KEY (`experimentId`) REFERENCES `experiments_datamanager` (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `experimental_variables_levels`
(
    `experimental_variables_variableId` bigint(20) NOT NULL,
    `unit`                              varchar(255) DEFAULT NULL,
    `value`                             varchar(255) DEFAULT NULL,
    KEY `FKfljdny9mdnh19bbm3ii3j4bic` (`experimental_variables_variableId`),
    CONSTRAINT `FKfljdny9mdnh19bbm3ii3j4bic` FOREIGN KEY (`experimental_variables_variableId`) REFERENCES `experimental_variables` (`variableId`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `experiments_datamanager_analytes`
(
    `experiments_datamanager_id` varchar(255) NOT NULL,
    `analytes`                   longtext DEFAULT NULL CHECK ( json_valid(`analytes`)),
    KEY `FKenl95t4n6dn8c90mcc9bdi7d3` (`experiments_datamanager_id`),
    CONSTRAINT `FKenl95t4n6dn8c90mcc9bdi7d3` FOREIGN KEY (`experiments_datamanager_id`) REFERENCES `experiments_datamanager` (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `experiments_datamanager_species`
(
    `experiments_datamanager_id` varchar(255) NOT NULL,
    `species`                    longtext DEFAULT NULL CHECK ( json_valid(`species`)),
    KEY `FK5jif824gfi7ho2dmk4lbp2cri` (`experiments_datamanager_id`),
    CONSTRAINT `FK5jif824gfi7ho2dmk4lbp2cri` FOREIGN KEY (`experiments_datamanager_id`) REFERENCES `experiments_datamanager` (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `experiments_datamanager_specimens`
(
    `experiments_datamanager_id` varchar(255) NOT NULL,
    `specimens`                  longtext DEFAULT NULL CHECK ( json_valid(`specimens`)),
    KEY `FKiebw7ho69dfx9osttd8sin73l` (`experiments_datamanager_id`),
    CONSTRAINT `FKiebw7ho69dfx9osttd8sin73l` FOREIGN KEY (`experiments_datamanager_id`) REFERENCES `experiments_datamanager` (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `jobrunr_backgroundjobservers`
(
    `id`                         char(36) CHARACTER SET utf8mb3 COLLATE utf8mb3_general_ci NOT NULL,
    `workerPoolSize`             int(11)                                                   NOT NULL,
    `pollIntervalInSeconds`      int(11)                                                   NOT NULL,
    `firstHeartbeat`             datetime(6)                                               NOT NULL,
    `lastHeartbeat`              datetime(6)                                               NOT NULL,
    `running`                    int(11)                                                   NOT NULL,
    `systemTotalMemory`          bigint(20)                                                NOT NULL,
    `systemFreeMemory`           bigint(20)                                                NOT NULL,
    `systemCpuLoad`              decimal(3, 2)                                             NOT NULL,
    `processMaxMemory`           bigint(20)                                                NOT NULL,
    `processFreeMemory`          bigint(20)                                                NOT NULL,
    `processAllocatedMemory`     bigint(20)                                                NOT NULL,
    `processCpuLoad`             decimal(3, 2)                                             NOT NULL,
    `deleteSucceededJobsAfter`   varchar(32)  DEFAULT NULL,
    `permanentlyDeleteJobsAfter` varchar(32)  DEFAULT NULL,
    `name`                       varchar(128) DEFAULT NULL,
    PRIMARY KEY (`id`),
    KEY `jobrunr_bgjobsrvrs_fsthb_idx` (`firstHeartbeat`),
    KEY `jobrunr_bgjobsrvrs_lsthb_idx` (`lastHeartbeat`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `jobrunr_jobs`
(
    `id`             char(36) CHARACTER SET utf8mb3 COLLATE utf8mb3_general_ci NOT NULL,
    `version`        int(11)                                                   NOT NULL,
    `jobAsJson`      mediumtext   DEFAULT NULL,
    `jobSignature`   varchar(512)                                              NOT NULL,
    `state`          varchar(36)                                               NOT NULL,
    `createdAt`      datetime(6)                                               NOT NULL,
    `updatedAt`      datetime(6)                                               NOT NULL,
    `scheduledAt`    datetime(6)  DEFAULT NULL,
    `recurringJobId` varchar(128) DEFAULT NULL,
    PRIMARY KEY (`id`),
    KEY `jobrunr_state_idx` (`state`),
    KEY `jobrunr_job_signature_idx` (`jobSignature`),
    KEY `jobrunr_job_created_at_idx` (`createdAt`),
    KEY `jobrunr_job_scheduled_at_idx` (`scheduledAt`),
    KEY `jobrunr_job_rci_idx` (`recurringJobId`),
    KEY `jobrunr_jobs_state_updated_idx` (`state`, `updatedAt`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `jobrunr_metadata`
(
    `id`        varchar(156) NOT NULL,
    `name`      varchar(92)  NOT NULL,
    `owner`     varchar(64)  NOT NULL,
    `value`     text         NOT NULL,
    `createdAt` datetime(6)  NOT NULL,
    `updatedAt` datetime(6)  NOT NULL,
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `jobrunr_migrations`
(
    `id`          char(36) CHARACTER SET utf8mb3 COLLATE utf8mb3_general_ci NOT NULL,
    `script`      varchar(64)                                               NOT NULL,
    `installedOn` varchar(29)                                               NOT NULL,
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `jobrunr_recurring_jobs`
(
    `id`        char(128) CHARACTER SET utf8mb3 COLLATE utf8mb3_general_ci NOT NULL,
    `version`   int(11)                                                    NOT NULL,
    `jobAsJson` text                                                       NOT NULL,
    `createdAt` bigint(20)                                                 NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `jobrunr_recurring_job_created_at_idx` (`createdAt`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `ngs_measurements`
(
    `measurement_id`   varchar(255) NOT NULL,
    `facility`         varchar(255) DEFAULT NULL,
    `flowcell`         varchar(255) DEFAULT NULL,
    `instrument`       longtext     DEFAULT NULL CHECK ( json_valid(`instrument`)),
    `libraryKit`       varchar(255) DEFAULT NULL,
    `measurementCode`  varchar(255) DEFAULT NULL,
    `IRI`              varchar(255) DEFAULT NULL,
    `label`            varchar(255) DEFAULT NULL,
    `projectId`        varchar(255) DEFAULT NULL,
    `registrationTime` datetime(6)  DEFAULT NULL,
    `samplePool`       varchar(255) DEFAULT NULL,
    `readType`         varchar(255) DEFAULT NULL,
    `runProtocol`      varchar(255) DEFAULT NULL,
    `measurementName`  varchar(255) DEFAULT NULL,
    PRIMARY KEY (`measurement_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `ontology_classes`
(
    `id`              bigint(20) NOT NULL,
    `classIri`        varchar(255)  DEFAULT NULL,
    `label`           varchar(1024) DEFAULT NULL,
    `name`            varchar(255)  DEFAULT NULL,
    `description`     varchar(2000) DEFAULT NULL,
    `ontology`        varchar(255)  DEFAULT NULL,
    `ontologyIri`     varchar(255)  DEFAULT NULL,
    `ontologyVersion` varchar(255)  DEFAULT NULL,
    PRIMARY KEY (`id`),
    FULLTEXT KEY `idx_fulltext_name` (`name`),
    FULLTEXT KEY `idx_fulltext_label` (`label`)
) ENGINE = MyISAM
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `ontology_classes_SEQ`
(
    `next_val` bigint(20) DEFAULT NULL
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `permissions`
(
    `id`          bigint(20) NOT NULL AUTO_INCREMENT,
    `description` varchar(255) DEFAULT NULL,
    `name`        varchar(255) DEFAULT NULL,
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `personal_access_tokens`
(
    `id`                  int(11) NOT NULL AUTO_INCREMENT,
    `creationDate`        datetime(6)    DEFAULT NULL,
    `description`         varchar(255)   DEFAULT NULL,
    `duration`            decimal(21, 0) DEFAULT NULL,
    `tokenId`             varchar(255)   DEFAULT NULL,
    `tokenValueEncrypted` varchar(255)   DEFAULT NULL,
    `userId`              varchar(255)   DEFAULT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `UK_n2uptwhyydh9ff51ak8wkpi6g` (`tokenValueEncrypted`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `pinned_projects`
(
    `userId`               varchar(255) NOT NULL,
    `projectId`            varchar(255) NOT NULL,
    `pinnedAt`             datetime(6)  NOT NULL,
    `projectCodeSnapshot`  varchar(255)  DEFAULT NULL,
    `projectTitleSnapshot` varchar(255)  DEFAULT NULL,
    PRIMARY KEY (`userId`, `projectId`),
    KEY `idx_pinned_projects_user_pinned_at` (`userId`, `pinnedAt`),
    CONSTRAINT `fk_pinned_projects_project` FOREIGN KEY (`projectId`) REFERENCES `projects_datamanager` (`projectId`) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `projects_offers`
(
    `projectIdentifier` varchar(255) NOT NULL,
    `offerIdentifier`   varchar(255) DEFAULT NULL,
    KEY `FKk2sfclbecq7f9htqutkw808xs` (`projectIdentifier`),
    CONSTRAINT `FKk2sfclbecq7f9htqutkw808xs` FOREIGN KEY (`projectIdentifier`) REFERENCES `projects_datamanager` (`projectId`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `proteomics_measurement`
(
    `measurement_id`         varchar(255) NOT NULL,
    `digestionEnzyme`        varchar(255) DEFAULT NULL,
    `digestionMethod`        varchar(255) DEFAULT NULL,
    `enrichmentMethod`       varchar(255) DEFAULT NULL,
    `facility`               varchar(255) DEFAULT NULL,
    `injectionVolume`        int(11)      DEFAULT NULL,
    `instrument`             longtext     DEFAULT NULL CHECK ( json_valid(`instrument`)),
    `labelType`              varchar(255) DEFAULT NULL,
    `lcColumn`               varchar(255) DEFAULT NULL,
    `lcmsMethod`             varchar(255) DEFAULT NULL,
    `measurementCode`        varchar(255) DEFAULT NULL,
    `IRI`                    varchar(255) DEFAULT NULL,
    `label`                  varchar(255) DEFAULT NULL,
    `projectId`              varchar(255) DEFAULT NULL,
    `registration`           datetime(6)  DEFAULT NULL,
    `samplePool`             varchar(255) DEFAULT NULL,
    `technicalReplicateName` varchar(255) DEFAULT NULL,
    `measurementName`        varchar(255) DEFAULT NULL,
    PRIMARY KEY (`measurement_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `ip_measurements`
(
    `measurement_id`       varchar(255) NOT NULL,
    `facility`             varchar(255) DEFAULT NULL,
    `mhcAntibody`          varchar(255) DEFAULT NULL,
    `mhcTypingMethod`      varchar(255) DEFAULT NULL,
    `enrichmentMethod`     varchar(255) DEFAULT NULL,
    `lcmsMethod`           varchar(255) DEFAULT NULL,
    `lcColumn`             varchar(255) DEFAULT NULL,
    `dataAcquisition`      varchar(255) DEFAULT NULL,
    `massRange`            varchar(255) DEFAULT NULL,
    `retentionTimeRange`   int(11)      DEFAULT NULL,
    `chargeRange`          varchar(255) DEFAULT NULL,
    `ionMobilityRange`     varchar(255) DEFAULT NULL,
    `sampleMass`           double       DEFAULT NULL,
    `sampleVolume`         double       DEFAULT NULL,
    `cycleFractionName`    varchar(255) DEFAULT NULL,
    `prepDate`             date         DEFAULT NULL,
    `msRunDate`            date         DEFAULT NULL,
    `comment`              varchar(255) DEFAULT NULL,
    `instrument`           longtext     DEFAULT NULL CHECK ( json_valid(`instrument`)),
    `instrumentName`       varchar(255) DEFAULT NULL,
    `samplePool`           varchar(255) DEFAULT NULL,
    `measurementCode`      varchar(255) DEFAULT NULL,
    `IRI`                  varchar(255) DEFAULT NULL,
    `label`                varchar(255) DEFAULT NULL,
    `projectId`            varchar(255) DEFAULT NULL,
    `registrationTime`     datetime(6)  DEFAULT NULL,
    `measurementName`      varchar(255) DEFAULT NULL,
    PRIMARY KEY (`measurement_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `purchase_offer`
(
    `id`           bigint(20) NOT NULL AUTO_INCREMENT,
    `file_content` longblob     DEFAULT NULL,
    `fileName`     varchar(255) DEFAULT NULL,
    `signed`       bit(1)     NOT NULL,
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `quality_control_upload`
(
    `id`            bigint(20) NOT NULL AUTO_INCREMENT,
    `experiment_id` varchar(255) DEFAULT NULL,
    `file_content`  longblob     DEFAULT NULL,
    `fileName`      varchar(255) DEFAULT NULL,
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `quality_control`
(
    `id`                      bigint(20) NOT NULL AUTO_INCREMENT,
    `projectId`               varchar(255) DEFAULT NULL,
    `providedOn`              datetime(6)  DEFAULT NULL,
    `qualityControlReference` bigint(20)   DEFAULT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `UK_ltx4csqq0sndl0vm9tnly0tem` (`qualityControlReference`),
    CONSTRAINT `FKmxonhr463uotnq2u62dt0gga1` FOREIGN KEY (`qualityControlReference`) REFERENCES `quality_control_upload` (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `roles`
(
    `id`          bigint(20) NOT NULL AUTO_INCREMENT,
    `description` varchar(255) DEFAULT NULL,
    `name`        varchar(255) DEFAULT NULL,
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `role_permission`
(
    `userRoleId`   bigint(20) NOT NULL,
    `permissionId` bigint(20) NOT NULL,
    KEY `FKqrvf0677p2qt9ymasidbqi8sf` (`permissionId`),
    KEY `FKe3r4gqu0shl2iox9v427uvwdw` (`userRoleId`),
    CONSTRAINT `FKe3r4gqu0shl2iox9v427uvwdw` FOREIGN KEY (`userRoleId`) REFERENCES `roles` (`id`),
    CONSTRAINT `FKqrvf0677p2qt9ymasidbqi8sf` FOREIGN KEY (`permissionId`) REFERENCES `permissions` (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `sample`
(
    `sample_id`           varchar(255) NOT NULL,
    `analysis_method`     varchar(255) DEFAULT NULL,
    `assigned_batch_id`   varchar(255) DEFAULT NULL,
    `batch`               varchar(255) DEFAULT NULL,
    `project_id`          varchar(255) DEFAULT NULL,
    `comment`             varchar(255) DEFAULT NULL,
    `experiment_id`       varchar(255) DEFAULT NULL,
    `experimentalGroupId` bigint(20)   DEFAULT NULL,
    `label`               varchar(255) DEFAULT NULL,
    `lastModified`        datetime(6)  DEFAULT NULL,
    `organism_id`         varchar(255) DEFAULT NULL,
    `registrationTime`    datetime(6)  DEFAULT NULL,
    `code`                varchar(255) DEFAULT NULL,
    `analyte`             text         DEFAULT NULL,
    `species`             text         DEFAULT NULL,
    `specimen`            text         DEFAULT NULL,
    PRIMARY KEY (`sample_id`),
    KEY `FK5glb6os4rlub6rb133xi1xj0y` (`experimentalGroupId`),
    CONSTRAINT `FK5glb6os4rlub6rb133xi1xj0y` FOREIGN KEY (`experimentalGroupId`) REFERENCES `experimental_group` (`experimentalGroupId`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `sample_batches`
(
    `id`           varchar(255) NOT NULL,
    `createdOn`    datetime(6)  DEFAULT NULL,
    `batchLabel`   varchar(255) DEFAULT NULL,
    `lastModified` datetime(6)  DEFAULT NULL,
    `isPilot`      bit(1)       DEFAULT NULL,
    `version`      int(11)      NOT NULL,
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `sample_batches_sampleid`
(
    `batch_id`  varchar(255) NOT NULL,
    `sample_id` varchar(255) DEFAULT NULL,
    KEY `FKqkox27nsufoigg0vkdpqryga` (`batch_id`),
    CONSTRAINT `FKqkox27nsufoigg0vkdpqryga` FOREIGN KEY (`batch_id`) REFERENCES `sample_batches` (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `sample_statistics_entry`
(
    `id`            bigint(20) NOT NULL AUTO_INCREMENT,
    `projectCode`   varchar(255) DEFAULT NULL,
    `projectId`     varchar(255) DEFAULT NULL,
    `sampleCounter` int(11)    NOT NULL,
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `service_purchase`
(
    `id`             bigint(20) NOT NULL AUTO_INCREMENT,
    `projectId`      varchar(255) DEFAULT NULL,
    `purchasedOn`    datetime(6)  DEFAULT NULL,
    `offerReference` bigint(20)   DEFAULT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `UK_8cs2g0gnxrgknqy4dhri6ltil` (`offerReference`),
    CONSTRAINT `FKhi0nqiffluv4ov42lkt6u03ac` FOREIGN KEY (`offerReference`) REFERENCES `purchase_offer` (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `specific_measurement_metadata_ngs`
(
    `measurement_id` varchar(255) NOT NULL,
    `comment`        varchar(255) DEFAULT NULL,
    `indexI5`        varchar(255) DEFAULT NULL,
    `indexI7`        varchar(255) DEFAULT NULL,
    `sample_id`      varchar(255) DEFAULT NULL,
    KEY `FK936j925a6pi06ojgafesihm5b` (`measurement_id`),
    KEY `FK_ngs_measurement_sample` (`sample_id`),
    CONSTRAINT `FK936j925a6pi06ojgafesihm5b` FOREIGN KEY (`measurement_id`) REFERENCES `ngs_measurements` (`measurement_id`),
    CONSTRAINT `FK_ngs_measurement_sample` FOREIGN KEY (`sample_id`) REFERENCES `sample` (`sample_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `specific_measurement_metadata_pxp`
(
    `measurement_id` varchar(255) NOT NULL,
    `comment`        varchar(255) DEFAULT NULL,
    `fractionName`   varchar(255) DEFAULT NULL,
    `label`          varchar(255) DEFAULT NULL,
    `sample_id`      varchar(255) DEFAULT NULL,
    KEY `FKn0pfbmn6xtywvflgsf5q1hbrh` (`measurement_id`),
    KEY `FK_pxp_measurement_sample` (`sample_id`),
    CONSTRAINT `FKn0pfbmn6xtywvflgsf5q1hbrh` FOREIGN KEY (`measurement_id`) REFERENCES `proteomics_measurement` (`measurement_id`),
    CONSTRAINT `FK_pxp_measurement_sample` FOREIGN KEY (`sample_id`) REFERENCES `sample` (`sample_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `specific_measurement_metadata_ip`
(
    `measurement_id` varchar(255) NOT NULL,
    `sample_id`      varchar(255) DEFAULT NULL,
    KEY `FKip_measurement_specific` (`measurement_id`),
    KEY `FK_ip_measurement_sample` (`sample_id`),
    CONSTRAINT `FKip_measurement_specific` FOREIGN KEY (`measurement_id`) REFERENCES `ip_measurements` (`measurement_id`),
    CONSTRAINT `FK_ip_measurement_sample` FOREIGN KEY (`sample_id`) REFERENCES `sample` (`sample_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `user_role`
(
    `id`     bigint(20) NOT NULL AUTO_INCREMENT,
    `userId` varchar(255) DEFAULT NULL,
    `roleId` bigint(20) NOT NULL,
    PRIMARY KEY (`id`),
    KEY `FKgjtm8gpb7flxkryafvaanmykq` (`roleId`),
    CONSTRAINT `FKgjtm8gpb7flxkryafvaanmykq` FOREIGN KEY (`roleId`) REFERENCES `roles` (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `users`
(
    `id`                varchar(255) NOT NULL,
    `active`            bit(1)       NOT NULL,
    `email`             varchar(255) DEFAULT NULL,
    `encryptedPassword` varchar(255) DEFAULT NULL,
    `fullName`          varchar(255) DEFAULT NULL,
    `registrationDate`  datetime(6)  DEFAULT NULL,
    `userName`          varchar(255) DEFAULT NULL,
    `oidcId`            varchar(255) DEFAULT NULL,
    `oidcIssuer`        varchar(255) DEFAULT NULL,
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Single-use, time-limited tokens behind email confirmation, password reset and the
-- set-password invitation (AUTH-R-05). Only the SHA-256 hash is stored; the raw token exists
-- once, in the outgoing email, and can never be read back.
--
-- Three nullable timestamps record how a token stopped being usable: consumedAt (used),
-- supersededAt (replaced when a newer token was issued for the same purpose), and expiry via
-- expiresAt. Kept separate so "was this link already used?" stays answerable.
--
-- expiresAt MUST be compared in application code against Instant.now(), never in SQL against
-- NOW(): every column here is datetime(6) with no timezone.
CREATE TABLE IF NOT EXISTS `user_verification_token`
(
    `id`           bigint(20)   NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `userId`       varchar(255) NOT NULL,
    `purpose`      varchar(32)  NOT NULL
        COMMENT 'EMAIL_CONFIRMATION | PASSWORD_RESET | SET_PASSWORD',
    `tokenHash`    char(64)     NOT NULL
        COMMENT 'Lower-case SHA-256 hex digest of a 32-byte SecureRandom token (Base64URL-encoded in the link). The raw token is never stored.',
    `createdAt`    datetime(6)  NOT NULL,
    `expiresAt`    datetime(6)  NOT NULL,
    `consumedAt`   datetime(6)  DEFAULT NULL
        COMMENT 'Set on first successful use. Non-NULL makes the token unusable.',
    `supersededAt` datetime(6)  DEFAULT NULL
        COMMENT 'Set when a newer token was issued for the same (userId, purpose). Non-NULL makes the token unusable.',

    UNIQUE KEY `uk_user_verification_token_hash` (`tokenHash`),
    KEY `idx_user_verification_token_user_purpose` (`userId`, `purpose`),
    KEY `idx_user_verification_token_expiry` (`expiresAt`),
    CONSTRAINT `FK_user_verification_token_user`
        FOREIGN KEY (`userId`) REFERENCES `users` (`id`)
            ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Server-side throttling for the unauthenticated auth flows: login, resend-confirmation,
-- resend-reset (AUTH-NFR-03). Replaces the client-side 30 s timer, which a page reload reset.
--
-- There is deliberately NO foreign key to `users`: an attempt against an address that does not
-- exist must be counted exactly like one against an address that does, or the presence or absence
-- of throttling answers "does this account exist?" — the enumeration oracle AUTH-NFR-03 forbids.
-- `attemptKey` is a SHA-256 digest, never a raw address.
--
-- `attemptCount` is incremented by the DATABASE (INSERT ... ON DUPLICATE KEY UPDATE), never
-- read-then-write: concurrent attempts would otherwise lose increments. `blockedUntil` is written
-- here but evaluated in Java against Instant.now(), never in SQL against NOW().
--
-- `scope` is an open varchar so origin-scope throttling and second-factor throttling can be added
-- without a schema change (see docs/migrations/NEXT.md, Migration #6).
CREATE TABLE IF NOT EXISTS `auth_attempt`
(
    `id`            bigint(20)  NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `scope`         varchar(32) NOT NULL,
    `attemptKey`    char(64)    NOT NULL,
    `attemptCount`  int(11)     NOT NULL DEFAULT 0,
    `windowStartAt` datetime(6) NOT NULL,
    `windowSeconds` int(11)     NOT NULL DEFAULT 900
        COMMENT 'Length of the counting window. Stored per row so the adapter compares the row\'s own window end against now, instead of a caller-computed boundary (which made the counter reset on every call).',
    `blockedUntil`  datetime(6) DEFAULT NULL,
    `lastAttemptAt` datetime(6) NOT NULL,

    UNIQUE KEY `uk_auth_attempt_scope_key` (`scope`, `attemptKey`),
    KEY `idx_auth_attempt_last` (`lastAttemptAt`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- =============================================================================
-- Self-governed second factor (MILESTONE-MFA)
--
-- Created here so a FRESH INSTALL matches an upgraded one: `ddl-auto` is `none` in
-- application.properties, so Hibernate never creates these tables and this file is the only
-- path a new installation has. Keeping them out would let a fresh deployment boot with the
-- login path querying a table that does not exist.
--
-- The foreign keys are inline (unlike the incremental scripts, which must add them
-- conditionally because a pre-existing database may have a `users` table with a different
-- charset). Here `users` is created in this same script with a pinned collation, so the
-- parent is known.
-- =============================================================================

CREATE TABLE IF NOT EXISTS `user_second_factor`
(
    `id`                 bigint(20)    NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `userId`             varchar(255)  NOT NULL,
    `type`               varchar(16)   NOT NULL
        COMMENT 'TOTP | WEBAUTHN (open set: a new type is added without DDL)',
    `secretCiphertext`   text
        COMMENT 'TOTP only. Base64(nonce||ciphertext||GCM tag), AES-256-GCM under the second-factor master key in the PKCS12 vault. Never a raw seed and never a PAT-style hash.',
    `webauthnCredential` text
        COMMENT 'WEBAUTHN only. Serialised credential. Public key material only: there is no server-side secret to leak.',
    `credentialId`       varchar(1024) DEFAULT NULL
        COMMENT 'WEBAUTHN only. Base64url credential id, globally unique: the assertion path looks a credential up by this value WITHOUT knowing the account. Never a secret.',
    `signatureCount`     bigint(20)    DEFAULT NULL
        COMMENT 'WEBAUTHN only. Signature counter, compared-and-set on every use so a frozen or rewound counter is detectable. NULL = the authenticator reports no counter; 0 is a different fact.',
    `displayName`        varchar(255)  NOT NULL
        COMMENT 'User-facing label. Not unique: rows are soft-deleted, so a removed factor must be re-addable under the same name.',
    `createdAt`          datetime(6)   NOT NULL,
    `lastUsedAt`         datetime(6)   DEFAULT NULL,
    `lastAcceptedStep`   bigint(20)    DEFAULT NULL
        COMMENT 'Highest RFC 6238 step accepted. Replay protection (MFA-20). A step counter, not a timestamp.',
    `disabledAt`         datetime(6)   DEFAULT NULL
        COMMENT 'Soft delete. A removed factor is never hard-deleted, so the record keeps showing when it existed and when it stopped.',
    KEY `idx_user_second_factor_user` (`userId`, `disabledAt`),
    UNIQUE KEY `uk_user_second_factor_credential` (`credentialId`),
    CONSTRAINT `chk_user_second_factor_shape`
        CHECK ((`type` = 'TOTP' AND `secretCiphertext` IS NOT NULL AND `webauthnCredential` IS NULL
                AND `credentialId` IS NULL AND `signatureCount` IS NULL)
            OR (`type` = 'WEBAUTHN' AND `webauthnCredential` IS NOT NULL AND
                `secretCiphertext` IS NULL AND `credentialId` IS NOT NULL)),
    CONSTRAINT `FK_user_second_factor_user` FOREIGN KEY (`userId`) REFERENCES `users` (`id`)
        ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `user_recovery_code`
(
    `id`            bigint(20)   NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `userId`        varchar(255) NOT NULL,
    `codeHash`      varchar(255) NOT NULL
        COMMENT 'Keyed HMAC-SHA-256 hex digest. Deterministic on purpose: the login path looks a code up by hash without knowing the account. Deliberately NOT vault-encrypted (ADR 0011 B1).',
    `createdAt`     datetime(6)  NOT NULL,
    `usedAt`        datetime(6)  DEFAULT NULL
        COMMENT 'Single use. Set inside the consuming transaction.',
    `invalidatedAt` datetime(6)  DEFAULT NULL
        COMMENT 'Set on regeneration: issuing a new set retires every unused code of the previous set. Usable only while usedAt and invalidatedAt are both NULL.',
    UNIQUE KEY `uk_user_recovery_code_hash` (`codeHash`),
    KEY `idx_user_recovery_code_user` (`userId`),
    CONSTRAINT `FK_user_recovery_code_user` FOREIGN KEY (`userId`) REFERENCES `users` (`id`)
        ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `user_mfa_grace`
(
    `userId`     varchar(255) NOT NULL PRIMARY KEY,
    `startedAt`  datetime(6)  NOT NULL
        COMMENT 'First login under `required` with no factor enrolled. The window is per account.',
    `graceUntil` datetime(6)  NOT NULL
        COMMENT 'Absolute deadline. Absence of this row means "grant a window now", never "deny".',
    `reminderDueSentAt`   datetime(6) DEFAULT NULL
        COMMENT 'When the "one day left" reminder was sent; keeps the reminder idempotent across restarts.',
    `reminderFinalSentAt` datetime(6) DEFAULT NULL
        COMMENT 'When the final "hours left" reminder was sent.',
    CONSTRAINT `FK_user_mfa_grace_user` FOREIGN KEY (`userId`) REFERENCES `users` (`id`)
        ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Append-only audit trail for the second-factor lifecycle (AUTH-R-04).
--
-- Deliberately NO foreign key to `users`: an audit row must survive the account it describes,
-- and a cascade would let a user deletion erase the evidence. `userId` is the identifier as it
-- stood at the time. No secret is ever written here — a factorId and an event type identify an
-- action sufficiently, and these rows are read by administrators.
CREATE TABLE IF NOT EXISTS `mfa_audit_event`
(
    `id`         bigint(20)   NOT NULL AUTO_INCREMENT,
    `userId`     varchar(255) NOT NULL,
    `actorId`    varchar(255) NOT NULL,
    `event`      varchar(48)  NOT NULL
        COMMENT 'factor_enrolled | factor_removed | factor_used | recovery_codes_generated | recovery_code_redeemed | reenrolment_link_issued',
    `outcome`    varchar(16)  NOT NULL
        COMMENT 'succeeded | rejected. Refusals are recorded because a burst of them is the signal.',
    `factorId`   bigint(20)   DEFAULT NULL,
    `origin`     varchar(64)  DEFAULT NULL
        COMMENT 'Coarse client origin/network group. NULL = unknown in this deployment, not "the same machine".',
    `occurredAt` datetime(6)  NOT NULL,
    PRIMARY KEY (`id`),
    KEY `idx_mfa_audit_event_user` (`userId`, `occurredAt`),
    KEY `idx_mfa_audit_event_occurred` (`occurredAt`),
    KEY `idx_mfa_audit_event_type` (`event`, `outcome`, `occurredAt`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `experiments_datamanager_confounding_variables`
(
    `id`           bigint(20)   NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `experimentId` VARCHAR(255) NOT NULL,
    `name`         VARCHAR(255) NOT NULL,
    KEY `FK_experiment_id` (`experimentId`),
    CONSTRAINT `FK_experiment_id` FOREIGN KEY (`experimentId`) REFERENCES `experiments_datamanager` (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `confounding_variable_levels`
(
    `id`         bigint(20)   NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `sampleId`   VARCHAR(255) NOT NULL,
    `variableId` bigint(20)   NOT NULL,
    `value`      VARCHAR(255) NOT NULL,
    KEY `FK_sample_id` (`sampleId`),
    CONSTRAINT `FK_sample_id` FOREIGN KEY (`sampleId`) REFERENCES `sample` (`sample_id`),
    KEY `FK_variable_id` (`variableId`),
    CONSTRAINT `FK_variable_id` FOREIGN KEY (`variableId`) REFERENCES `experiments_datamanager_confounding_variables` (`id`)
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `announcements`
(
    `id`         bigint(20)   NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `start_time` datetime(6)  NOT NULL,
    `end_time`   datetime(6)  NOT NULL,
    `message`    VARCHAR(255) NOT NULL
) ENGINE = InnoDB
  AUTO_INCREMENT = 1
  DEFAULT CHARSET = utf8mb4
  COLLATE utf8mb4_unicode_ci;



DROP VIEW IF EXISTS data_management.project_measurements;

CREATE view data_management.project_measurements as
SELECT `projects`.`projectId`                            AS `projectId`,

       COALESCE(`proteomics`.`amountPxpMeasurements`, 0) AS `amountPxpMeasurements`, -- do not allow null values
       COALESCE(`ngs`.`amountNgsMeasurements`, 0)        AS `amountNgsMeasurements`,  -- do not allow null values
       COALESCE(`ip`.`amountIpMeasurements`, 0)          AS `amountIpMeasurements`    -- do not allow null values
FROM (projects_datamanager projects LEFT JOIN (SELECT ngs.`projectId`              AS `projectId`,
                                                      count(ngs.`measurementCode`) AS `amountNgsMeasurements`
                                               FROM ngs_measurements ngs
                                               GROUP BY ngs.`projectId`) AS `ngs`
      ON (`projects`.`projectId` = `ngs`.`projectId`))
         LEFT JOIN (SELECT `projects`.`projectId`        AS `projectId`,
                           `pxp`.`amountPxpMeasurements` AS `amountPxpMeasurements`
                    from (`data_management`.`projects_datamanager` `projects` left join (select `p`.`projectId`              AS `pID`,
                                                                                                count(`p`.`measurementCode`) AS `amountPxpMeasurements`
                                                                                         from `data_management`.`proteomics_measurement` `p`
                                                                                         group by `p`.`projectId`) `pxp`
                          on (`projects`.`projectId` = `pxp`.`pID`))) `proteomics`
                   on (`projects`.`projectId` = `proteomics`.`projectId`)
         LEFT JOIN (SELECT `ip`.`projectId`              AS `projectId`,
                           count(`ip`.`measurementCode`) AS `amountIpMeasurements`
                    FROM `data_management`.`ip_measurements` `ip`
                    GROUP BY `ip`.`projectId`) AS `ip`
                   ON (`projects`.`projectId` = `ip`.`projectId`);

DROP VIEW IF EXISTS data_management.project_userinfo;

CREATE VIEW data_management.project_userinfo as
SELECT `o_identity`.`object_id_identity` AS `projectId`,
       `u`.`userName`                    AS `userName`,
       `u`.`id`                          AS `userId`
FROM (((`data_management`.`acl_entry` LEFT JOIN (SELECT `sid`.`id`        AS `id`,
                                                        `sid`.`principal` AS `principal`,
                                                        `sid`.`sid`       AS `sid`
                                                 FROM `data_management`.`acl_sid` `sid`
                                                 WHERE `sid`.`principal` = 1) `sid`
        on (`data_management`.`acl_entry`.`sid` = `sid`.`id`)) LEFT JOIN `data_management`.`users` `u`
       on (`sid`.`sid` = `u`.`id`)) LEFT JOIN `data_management`.`acl_object_identity` `o_identity`
      on (`data_management`.`acl_entry`.`acl_object_identity` = `o_identity`.`id`))
WHERE `sid`.`sid` IS NOT NULL;

DROP VIEW IF EXISTS data_management.project_overview;

CREATE VIEW project_overview AS
SELECT `pd`.`projectId`                     AS `projectId`,
       `pd`.`projectCode`                   AS `projectCode`,
       `pd`.`projectTitle`                  AS `projectTitle`,
       `pd`.`lastModified`                  AS `lastModified`,
       `pd`.`principalInvestigatorFullName` AS `principalInvestigatorFullName`,
       `pd`.`projectManagerFullName`        AS `projectManagerFullName`,
       `pd`.`responsibePersonFullName`      AS `responsibePersonFullName`,
       `m`.`amountNgsMeasurements`          AS `amountNgsMeasurements`,
       `m`.`amountPxpMeasurements`          AS `amountPxpMeasurements`,
       `m`.`amountIpMeasurements`           AS `amountIpMeasurements`,
       `users`.`usernames`                  AS `usernames`,
       `users`.`userInfos`                  AS `userInfos`,
       COALESCE(connected_datasets.connectedDatasetCount,   0) AS `connectedDatasetCount`,
       COALESCE(connected_datasets.openDatasetCount,        0) AS `openDatasetCount`,
       COALESCE(connected_datasets.restrictedDatasetCount,  0) AS `restrictedDatasetCount`,
       connected_datasets.lastConnectedOn                      AS `lastConnectedOn`
FROM projects_datamanager pd
         LEFT JOIN project_measurements m ON pd.projectId = m.projectId
         LEFT JOIN (SELECT project_userinfo.projectId,
                           GROUP_CONCAT(project_userinfo.userName SEPARATOR ', ') AS `usernames`,
                           JSON_ARRAYAGG(JSON_OBJECT('userId', project_userinfo.userId, 'userName',
                                                     project_userinfo.userName))  AS `userInfos`
                    FROM project_userinfo
                    GROUP BY projectId) AS users ON users.projectId = pd.projectId
         LEFT JOIN (
             SELECT
                 `project_id`,
                 COUNT(*)                                                            AS connectedDatasetCount,
                 SUM(CASE WHEN `access_level` = 'PUBLIC'     THEN 1 ELSE 0 END)      AS openDatasetCount,
                 SUM(CASE WHEN `access_level` = 'RESTRICTED' THEN 1 ELSE 0 END)      AS restrictedDatasetCount,
                 MAX(`connected_on`)                                                 AS lastConnectedOn
             FROM `associated_dataset`
             WHERE `connection_state` = 'CONNECTED'
             GROUP BY `project_id`
         ) AS connected_datasets ON connected_datasets.project_id = pd.projectId;

CREATE OR REPLACE VIEW v_ngs_measurement_sample_json AS
SELECT m.measurement_id,
       m.facility,
       m.flowcell,
       m.instrument,
       m.libraryKit,
       m.measurementCode,
       m.measurementName,
       m.IRI,
       m.label                                                                           AS measurement_label,
       m.projectId,
       m.registrationTime,
       m.samplePool,
       m.readType,
       m.runProtocol,

    /* Per-measurement JSON array of samples (keeps sample fields paired) */
       IFNULL((SELECT JSON_ARRAYAGG(
                              JSON_OBJECT(
                                      'sample_id', s.sample_id,
                                      'code', s.code,
                                      'label', s.label,
                                      'indexI7', smm2.indexI7,
                                      'indexI5', smm2.indexI5,
                                      'comment', smm2.comment
                              )
                              ORDER BY s.code
                      )
               FROM specific_measurement_metadata_ngs smm2
                        LEFT JOIN sample s ON s.sample_id = smm2.sample_id
               WHERE smm2.measurement_id = m.measurement_id),
              JSON_ARRAY())                                                              AS samples_json,

    /* Per-measurement distinct experiment IDs (top-level, not in JSON) */
       (SELECT GROUP_CONCAT(DISTINCT s2.experiment_id ORDER BY s2.experiment_id SEPARATOR ',')
        FROM specific_measurement_metadata_ngs smm2
                 JOIN sample s2 ON s2.sample_id = smm2.sample_id
        WHERE smm2.measurement_id = m.measurement_id)                                    AS experiment_ids,

    /* Single experiment_id if unique; NULL if mixed or none */
       (SELECT CASE
                   WHEN COUNT(DISTINCT s2.experiment_id) = 1
                       THEN MIN(s2.experiment_id)
                   ELSE NULL END
        FROM specific_measurement_metadata_ngs smm2
                 JOIN sample s2 ON s2.sample_id = smm2.sample_id
        WHERE smm2.measurement_id = m.measurement_id)                                    AS experiment_id,

    /* Handy count */
       JSON_LENGTH(IFNULL((SELECT JSON_ARRAYAGG(JSON_OBJECT('sample_id', s.sample_id))
                           FROM specific_measurement_metadata_ngs smm2
                                    LEFT JOIN sample s ON s.sample_id = smm2.sample_id
                           WHERE smm2.measurement_id = m.measurement_id),
                          JSON_ARRAY()))                                                 AS sample_count,

    /* remote_measurement_data via measurementCode */
       rmd.file_count,
       rmd.file_types,
       rmd.registration_at,
       rmd.total_filesize_bytes,
       rmd.updated_at                                                                    AS rmd_updated_at,
       rmd.deleted                                                                       AS rmd_deleted,
       rmd.last_sync_at
FROM ngs_measurements m
         INNER JOIN remote_measurement_data rmd
                    ON rmd.measurement_id = m.measurementCode;

CREATE OR REPLACE VIEW v_pxp_measurement_sample_json AS
SELECT p.measurement_id,
       p.digestionEnzyme,
       p.digestionMethod,
       p.enrichmentMethod,
       p.facility,
       p.injectionVolume,
       p.instrument,
       p.labelType,
       p.lcColumn,
       p.lcmsMethod,
       p.measurementCode,
       p.measurementName,
       p.IRI,
       p.label                                                                           AS measurement_label,
       p.projectId,
       p.registration,
       p.samplePool,
       p.technicalReplicateName,

    /* Per-measurement JSON array of samples (keeps sample fields paired) */
       IFNULL((SELECT JSON_ARRAYAGG(
                              JSON_OBJECT(
                                      'sample_id', s.sample_id,
                                      'code', s.code,
                                      'label', s.label,
                                      'fractionName', pxp2.fractionName,
                                      'metaLabel', pxp2.label,
                                      'comment', pxp2.comment
                              )
                              ORDER BY s.code
                      )
               FROM specific_measurement_metadata_pxp pxp2
                        LEFT JOIN sample s ON s.sample_id = pxp2.sample_id
               WHERE pxp2.measurement_id = p.measurement_id),
              JSON_ARRAY())                                                              AS samples_json,

    /* Per-measurement distinct experiment IDs (top-level, not in JSON) */
       (SELECT GROUP_CONCAT(DISTINCT s2.experiment_id ORDER BY s2.experiment_id SEPARATOR ',')
        FROM specific_measurement_metadata_pxp pxp2
                 JOIN sample s2 ON s2.sample_id = pxp2.sample_id
        WHERE pxp2.measurement_id = p.measurement_id)                                    AS experiment_ids,

    /* Single experiment_id if unique; NULL if mixed or none */
       (SELECT CASE
                   WHEN COUNT(DISTINCT s2.experiment_id) = 1
                       THEN MIN(s2.experiment_id)
                   ELSE NULL END
        FROM specific_measurement_metadata_pxp pxp2
                 JOIN sample s2 ON s2.sample_id = pxp2.sample_id
        WHERE pxp2.measurement_id = p.measurement_id)                                    AS experiment_id,

    /* Handy count */
       JSON_LENGTH(IFNULL((SELECT JSON_ARRAYAGG(JSON_OBJECT('sample_id', s.sample_id))
                           FROM specific_measurement_metadata_pxp pxp2
                                    LEFT JOIN sample s ON s.sample_id = pxp2.sample_id
                           WHERE pxp2.measurement_id = p.measurement_id),
                          JSON_ARRAY()))                                                 AS sample_count,

    /* remote_measurement_data via measurementCode */
       rmd.file_count,
       rmd.file_types,
       rmd.registration_at,
       rmd.total_filesize_bytes,
       rmd.updated_at                                                                    AS rmd_updated_at,
       rmd.deleted                                                                       AS rmd_deleted,
       rmd.last_sync_at
FROM proteomics_measurement p
         INNER JOIN remote_measurement_data rmd
                    ON rmd.measurement_id = p.measurementCode;


-- ============================================================================
-- IP MEASUREMENT SAMPLE JSON VIEW
-- Uses correlated subqueries (same pattern as v_ngs_measurement_sample_json
-- and v_pxp_measurement_sample_json).  IP measurements have a 1:1
-- sample-to-measurement relationship, so per-measurement aggregation is
-- cheap and the view stays performant.
-- ============================================================================
CREATE OR REPLACE VIEW v_ip_measurement_sample_json AS
SELECT ip.measurement_id,
       ip.facility,
       ip.mhcAntibody,
       ip.mhcTypingMethod,
       ip.enrichmentMethod,
       ip.lcmsMethod,
       ip.lcColumn,
       ip.dataAcquisition,
       ip.massRange,
       ip.retentionTimeRange,
       ip.chargeRange,
       ip.ionMobilityRange,
       ip.sampleMass,
       ip.sampleVolume,
       ip.cycleFractionName,
       ip.prepDate,
       ip.msRunDate,
       ip.comment,
       ip.instrument,
       ip.instrumentName,
       ip.samplePool,
       ip.measurementCode,
       ip.measurementName,
       ip.IRI,
       ip.label                                                                        AS measurement_label,
       ip.projectId,
       ip.registrationTime,

       /* Per-measurement JSON array of samples (keeps sample fields paired) */
       IFNULL((SELECT JSON_ARRAYAGG(JSON_OBJECT(
               'sample_id', s.sample_id,
               'code', s.code,
               'label', s.label
       )
       )
       FROM specific_measurement_metadata_ip smm
       LEFT JOIN sample s ON s.sample_id = smm.sample_id
       WHERE smm.measurement_id = ip.measurement_id
       ORDER BY s.code),
              JSON_ARRAY())                                                          AS samples_json,

       /* Per-measurement distinct experiment IDs (top-level, not in JSON) */
       (SELECT GROUP_CONCAT(DISTINCT s2.experiment_id ORDER BY s2.experiment_id SEPARATOR ',')
        FROM specific_measurement_metadata_ip smm2
        JOIN sample s2 ON s2.sample_id = smm2.sample_id
        WHERE smm2.measurement_id = ip.measurement_id)                              AS experiment_ids,

       /* Single experiment_id if unique; NULL if mixed or none */
       (SELECT CASE
                   WHEN COUNT(DISTINCT s2.experiment_id) = 1
                       THEN MIN(s2.experiment_id)
                   ELSE NULL END
        FROM specific_measurement_metadata_ip smm2
        JOIN sample s2 ON s2.sample_id = smm2.sample_id
        WHERE smm2.measurement_id = ip.measurement_id)                              AS experiment_id,

       /* Handy count */
       JSON_LENGTH(IFNULL((SELECT JSON_ARRAYAGG(JSON_OBJECT('sample_id', s.sample_id))
                           FROM specific_measurement_metadata_ip smm3
                           LEFT JOIN sample s ON s.sample_id = smm3.sample_id
                           WHERE smm3.measurement_id = ip.measurement_id),
                          JSON_ARRAY()))                                                     AS sample_count,

       /* remote_measurement_data via measurementCode */
       rmd.file_count,
       rmd.file_types,
       rmd.registration_at,
       rmd.total_filesize_bytes,
       rmd.updated_at                                                                AS rmd_updated_at,
       rmd.deleted                                                                   AS rmd_deleted,
       rmd.last_sync_at
FROM ip_measurements ip
         INNER JOIN remote_measurement_data rmd
                    ON rmd.measurement_id = ip.measurementCode;

-- ===========================================================================
-- Associated Dataset
-- Per ADR-0001: source-agnostic aggregate within project-management bounded
-- context. Source-specific metadata is stored as a MariaDB JSON blob; a
-- small set of "universal columns" (title, pid, version, publication_date)
-- are extracted to regular columns for SQL sort/filter.
-- Soft-delete: connection_state = 'REMOVED' keeps the row as an audit
-- tombstone; active queries filter it out.
-- ===========================================================================
CREATE TABLE IF NOT EXISTS `associated_dataset`
(
    `id`                varchar(36) NOT NULL,
    `project_id`        varchar(36)     NOT NULL,
    `source_type`       varchar(32)     NOT NULL    COMMENT 'e.g. INVENIO_RDM',
    `external_handle`   varchar(512)    NOT NULL    COMMENT 'record ID on the source',
    `connection_state`  varchar(16)     NOT NULL    COMMENT 'CONNECTED | REMOVED (soft-delete)',
    `access_level`      varchar(16)     NOT NULL    COMMENT 'coarse access, derived from metadata',

    -- Universal columns (source-agnostic, used for sort/filter)
    `title`             varchar(1024)   DEFAULT NULL,
    `pid`               varchar(255)    DEFAULT NULL,
    `version`           varchar(32)     DEFAULT NULL,
    `publication_date`  date            DEFAULT NULL,

    -- Source-specific metadata (opaque JSON; see ResourceMetadata hierarchy)
    `resource_metadata` json            DEFAULT NULL,

    -- Connection metadata
    `connected_by`      varchar(255)    NOT NULL,
    `connected_on`      timestamp(3)    NOT NULL,
    `experiment_id`     varchar(36)     DEFAULT NULL COMMENT 'optional experiment association',
    `last_synced_at`    timestamp(3)    DEFAULT NULL,

    -- Generated column for partial unique index: NULL when REMOVED so that
    -- MariaDB excludes tombstoned rows from the uniqueness check.
    `active_pid`        varchar(255) GENERATED ALWAYS AS
                                        (CASE WHEN `connection_state` <> 'REMOVED' THEN `pid` ELSE NULL END) VIRTUAL,

    PRIMARY KEY (`id`),
    KEY `idx_assoc_ds_project`          (`project_id`),
    KEY `idx_assoc_ds_state`            (`connection_state`),
    KEY `idx_assoc_ds_source_type`      (`source_type`),
    KEY `idx_assoc_ds_project_state`    (`project_id`, `connection_state`),
    UNIQUE KEY `uk_assoc_ds_project_pid` (`project_id`, `active_pid`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- ===========================================================================
-- User External Credential
-- Per ADR-0002 S2: per-user, per-instance personal access tokens for external
-- data providers. The master AES-256 key lives in the PKCS12 vault (deploy
-- time); each token is individually AES-GCM-encrypted (nonce + ciphertext +
-- tag) and stored as a VARBINARY blob. Any HA node can decrypt (same key,
-- shared DB).
--
-- The table is source-agnostic: `source_type` + `instance_id` together
-- identify the provider and instance. Adding a second provider requires no
-- schema change — just insert rows with a different `source_type`.
-- ===========================================================================
CREATE TABLE IF NOT EXISTS `user_external_credential`
(
    `id`                varchar(36)     NOT NULL,
    `user_id`           varchar(255)    NOT NULL    COMMENT 'DM user ID',
    `source_type`       varchar(32)     NOT NULL    COMMENT 'e.g. INVENIO_RDM — matches SourceType enum',
    `instance_id`       varchar(64)     NOT NULL    COMMENT 'matches InstanceConfig.id (e.g. zenodo, fdat)',
    `encrypted_token`   varbinary(512)  NOT NULL    COMMENT 'AES-256-GCM: 12-byte nonce ‖ ciphertext ‖ 16-byte auth tag',
    `status`            varchar(16)     NOT NULL    COMMENT 'VALID | INVALIDATED',
    `created_at`        timestamp(3)    NOT NULL,
    `updated_at`        timestamp(3)    NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_src_instance` (`user_id`, `source_type`, `instance_id`),
    KEY `idx_cred_user` (`user_id`),
    KEY `idx_cred_user_src` (`user_id`, `source_type`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `user_group`
(
    `id`          varchar(36)  NOT NULL,
    `name`        varchar(80)  NOT NULL,
    `description` varchar(500) DEFAULT NULL,
    `type`        varchar(16)  NOT NULL,
    `status`      varchar(16)  NOT NULL,
    `created_by`  varchar(255) NOT NULL,
    `created_at`  datetime(6)  NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_group_name` (`name`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `group_membership`
(
    `group_id`  varchar(36)  NOT NULL,
    `user_id`   varchar(255) NOT NULL,
    `role`      varchar(16)  NOT NULL,
    `joined_at` datetime(6)  NOT NULL,
    PRIMARY KEY (`group_id`, `user_id`),
    KEY `idx_group_membership_user` (`user_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `profile_picture`
(
    `id`           bigint(20)   NOT NULL AUTO_INCREMENT,
    `owner_type`   varchar(16)  NOT NULL,
    `owner_id`     varchar(255) NOT NULL,
    `content_type` varchar(32)  NOT NULL,
    `content_hash` char(64)     NOT NULL,
    `width`        smallint     NOT NULL,
    `height`       smallint     NOT NULL,
    `data`         mediumblob   NOT NULL,
    `updated_at`   datetime(6)  NOT NULL,
    `updated_by`   varchar(255) NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_profile_picture_owner` (`owner_type`, `owner_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `profile_picture_audit`
(
    `id`                   bigint(20)   NOT NULL AUTO_INCREMENT,
    `owner_type`           varchar(16)  NOT NULL,
    `owner_id`             varchar(255) NOT NULL,
    `action`               varchar(16)  NOT NULL,
    `actor_id`             varchar(255) NOT NULL,
    `previous_content_hash` char(64)    DEFAULT NULL,
    `new_content_hash`     char(64)     NOT NULL,
    `created_at`           datetime(6)  NOT NULL,
    `reviewed`             bit(1)       NOT NULL DEFAULT b'0',
    `reviewed_by`          varchar(255) DEFAULT NULL,
    `reviewed_at`          datetime(6)  DEFAULT NULL,
    PRIMARY KEY (`id`),
    KEY `idx_profile_picture_audit_owner` (`owner_type`, `owner_id`, `created_at`),
    KEY `idx_profile_picture_audit_created` (`created_at`),
    KEY `idx_profile_picture_audit_reviewed` (`reviewed`, `created_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;
