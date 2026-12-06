package org.tvbox.smarttubeproxy;

import android.content.SharedPreferences;

enum ProxySettings {
    SOURCES("Обновление источников, мин", 15, 5, 15, 30, 60),
    ACTIVE("Проверка активного прокси, с", 60, 30, 60, 120, 300),
    RESERVE("Проверка резерва, мин", 5, 2, 5, 10, 15),
    CONNECT("Таймаут соединения, с", 5, 2, 5, 10, 15),
    REQUEST("Таймаут запроса, с", 15, 5, 10, 15, 30),
    PARALLEL("Параллельных проверок", 16, 2, 4, 8, 16),
    MINIMUM("Минимальная скорость, Мбит/с", 10, 5, 10, 20, 35),
    TARGET("Целевая скорость, Мбит/с", 35, 10, 20, 35, 50),
    LATENCY("Целевая задержка, мс", 500, 250, 500, 750, 1000),
    RESERVES("Размер резерва", 5, 0, 1, 3, 5),
    SOCKS("Приоритет SOCKS5", 1, 0, 1),
    HISTORY("Хранение журнала, дни", 7, 1, 3, 7, 14);

    final String label;
    final int defaultValue;
    final int[] options;

    ProxySettings(String label, int defaultValue, int... options) {
        this.label = label;
        this.defaultValue = defaultValue;
        this.options = options;
    }

    int get(SharedPreferences preferences) {
        return preferences.getInt(name(), defaultValue);
    }

    String format(int value) {
        return this == SOCKS ? (value == 1 ? "Да" : "Нет") : Integer.toString(value);
    }
}
