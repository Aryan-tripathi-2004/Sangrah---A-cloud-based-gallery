package com.example.Media.application.service.interfaces;

import java.util.List;

/**
 * Service contract for asynchronous physical storage purge operations.
 * Decouples sequential disk and remote storage I/O from HTTP worker threads.
 */
public interface IAsyncStoragePurgeWorker {

    void purgeStorageKeysAsync(List<String> storageKeys);

    void purgeStorageKeyAsync(String storageKey);

    void purgeStorageKeyAndClearReferenceAsync(String mediaId, String storageKey);
}
