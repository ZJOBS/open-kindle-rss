package com.openkindlerss.identity.application;

import java.util.UUID;

public interface SessionStore {

    UUID create(SessionDraft draft);
}
