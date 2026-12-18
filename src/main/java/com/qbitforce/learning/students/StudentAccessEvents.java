package com.qbitforce.learning.students;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * In-process student event bus (SSE). When we run 2+ app servers, replace with Redis pub/sub
 * (step 1H) so revoke events reach every node.
 */
@Component
public class StudentAccessEvents {

  private final ConcurrentHashMap<Long, CopyOnWriteArrayList<SseEmitter>> emitters =
      new ConcurrentHashMap<>();
  private final ScheduledExecutorService heartbeat =
      Executors.newSingleThreadScheduledExecutor(
          runnable -> {
            Thread thread = new Thread(runnable, "student-sse-heartbeat");
            thread.setDaemon(true);
            return thread;
          });

  public StudentAccessEvents() {
    heartbeat.scheduleAtFixedRate(this::pingAll, 25, 25, TimeUnit.SECONDS);
  }

  public SseEmitter subscribe(Long userId) {
    SseEmitter emitter = new SseEmitter(0L);
    emitters.computeIfAbsent(userId, id -> new CopyOnWriteArrayList<>()).add(emitter);
    Runnable remove =
        () -> {
          List<SseEmitter> list = emitters.get(userId);
          if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
              emitters.remove(userId, list);
            }
          }
        };
    emitter.onCompletion(remove);
    emitter.onTimeout(remove);
    emitter.onError((error) -> remove.run());
    try {
      emitter.send(SseEmitter.event().name("connected").data(Map.of("ok", true)));
    } catch (IOException exception) {
      remove.run();
      emitter.completeWithError(exception);
    }
    return emitter;
  }

  public void publishAccessChanged(Long userId, Long courseId) {
    send(userId, Map.of("type", "ACCESS_CHANGED", "courseId", courseId));
  }

  public void publishSessionRevoked(Long userId) {
    send(userId, Map.of("type", "SESSION_REVOKED"));
  }

  public void publishProgress(Long userId, Long courseId, Map<String, Object> progress) {
    Map<String, Object> payload = new java.util.LinkedHashMap<>();
    payload.put("type", "PROGRESS");
    payload.put("courseId", courseId);
    payload.put("progress", progress);
    send(userId, payload);
  }

  public void publishModuleUnlocked(Long userId, Long courseId, Long moduleId) {
    send(userId, Map.of("type", "MODULE_UNLOCKED", "courseId", courseId, "moduleId", moduleId));
  }

  private void send(Long userId, Map<String, Object> payload) {
    List<SseEmitter> list = emitters.get(userId);
    if (list == null || list.isEmpty()) {
      return;
    }
    for (SseEmitter emitter : list) {
      try {
        emitter.send(SseEmitter.event().name("student").data(payload));
      } catch (Exception exception) {
        list.remove(emitter);
        try {
          emitter.complete();
        } catch (Exception ignored) {
          // already closed
        }
      }
    }
  }

  private void pingAll() {
    for (Map.Entry<Long, CopyOnWriteArrayList<SseEmitter>> entry : emitters.entrySet()) {
      for (SseEmitter emitter : entry.getValue()) {
        try {
          emitter.send(SseEmitter.event().comment("ping"));
        } catch (Exception exception) {
          entry.getValue().remove(emitter);
          try {
            emitter.complete();
          } catch (Exception ignored) {
            // already closed
          }
        }
      }
    }
  }
}
