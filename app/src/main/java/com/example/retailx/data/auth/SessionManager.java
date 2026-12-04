package com.example.retailx.data.auth;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

public class SessionManager {

    public static final class SessionExpiredEvent {
        public final String errorCode;
        public final String message;

        public SessionExpiredEvent(String errorCode, String message) {
            this.errorCode = errorCode;
            this.message = message;
        }
    }

    private final MutableLiveData<SessionExpiredEvent> sessionExpiredEvent = new MutableLiveData<>();

    public LiveData<SessionExpiredEvent> getSessionExpiredEvent() {
        return sessionExpiredEvent;
    }

    public void notifySessionExpired(String errorCode, String message) {
        sessionExpiredEvent.postValue(new SessionExpiredEvent(errorCode, message));
    }

    public void clearSessionExpiredEvent() {
        sessionExpiredEvent.setValue(null);
    }
}
