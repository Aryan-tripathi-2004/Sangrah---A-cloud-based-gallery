package com.example.Event.application.service.interfaces;

/**
 * Segregated internal contract dedicated exclusively to permanent user account
 * cascade cleanup within Event service.
 */
public interface IEventAccountPurgeService {

    void purgeAllUserEventData(String userId);
}
