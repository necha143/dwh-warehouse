package ru.itmo.dwh.service.generator;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.itmo.dwh.entity.GeneratorStateEntry;
import ru.itmo.dwh.repository.GeneratorStateRepository;

/** Служебное состояние генератора в таблице wh.generator_state (номера запусков, последняя дата). */
@Component
@RequiredArgsConstructor
class GeneratorState {

    private final GeneratorStateRepository repo;

    String get(String key) {
        return repo.findById(key).map(GeneratorStateEntry::getStateValue).orElse(null);
    }

    void put(String key, String value) {
        repo.save(new GeneratorStateEntry(key, value));
    }

    /** Увеличивает счётчик запусков и возвращает новое значение (1, 2, 3...). */
    int nextRun(String key) {
        String v = get(key);
        int n = (v == null ? 0 : Integer.parseInt(v)) + 1;
        put(key, String.valueOf(n));
        return n;
    }
}
