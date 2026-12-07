package com.emitracker.domain.notification;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Keeps sent notifications in memory. Stands in for a real channel in tests and demos. */
public final class InMemoryNotificationSender implements NotificationSender {

    private final List<Notification> sent = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void send(Notification notification) {
        sent.add(notification);
    }

    public List<Notification> getSent() {
        synchronized (sent) {
            return List.copyOf(sent);
        }
    }
}
