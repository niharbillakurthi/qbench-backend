package com.qbitforce.learning.enquiry;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
public class EnquiryEvents {

  private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

  public SseEmitter subscribe() {
    SseEmitter emitter = new SseEmitter(0L);
    emitters.add(emitter);
    emitter.onCompletion(() -> emitters.remove(emitter));
    emitter.onTimeout(() -> emitters.remove(emitter));
    emitter.onError((error) -> emitters.remove(emitter));
    try {
      emitter.send(SseEmitter.event().name("connected").data("ok"));
    } catch (IOException exception) {
      emitters.remove(emitter);
      emitter.completeWithError(exception);
    }
    return emitter;
  }

  public void publish() {
    for (SseEmitter emitter : emitters) {
      try {
        emitter.send(SseEmitter.event().name("enquiry").data("changed"));
      } catch (Exception exception) {
        emitters.remove(emitter);
        try {
          emitter.complete();
        } catch (Exception ignored) {
          // already closed
        }
      }
    }
  }
}
