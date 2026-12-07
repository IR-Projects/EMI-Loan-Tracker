package com.emitracker.domain.notification;

/** One delivery channel. Email, SMS and push senders are separate implementations. */
@FunctionalInterface
public interface NotificationSender {

    void send(Notification notification);
}
