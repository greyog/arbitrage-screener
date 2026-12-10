package com.github.tink_api_with_charts.screener.service;

import com.github.tink_api_with_charts.screener.SpreadInfo;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class SseService {

    // Потокобезопасный список активных подключений
    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    public SseEmitter subscribe() {
        // 0L = бесконечный таймаут (иначе Spring разорвет соединение через 30 сек)
        SseEmitter emitter = new SseEmitter(0L);
        emitters.add(emitter);

        // Обязательно удаляем emitter при закрытии вкладки или ошибке
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(e -> emitters.remove(emitter));

        return emitter;
    }

    // Метод для вызова из любого внешнего сервиса или потока
    public void broadcastRowUpdate(SpreadInfo row) {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event()
                        .id(row.getPair())
                        .name("row-update")
                        .data(row));
            } catch (IOException e) {
                // Если клиент отключился, удаляем мертвый emitter
                emitters.remove(emitter);
            }
        }
    }
}
