package com.invitemagic.storage;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(AssetStorageProperties.class)
public class AssetStorageConfiguration {}
