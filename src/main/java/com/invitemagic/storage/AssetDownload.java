package com.invitemagic.storage;

import org.springframework.core.io.Resource;

public record AssetDownload(Resource resource,long length) {}
