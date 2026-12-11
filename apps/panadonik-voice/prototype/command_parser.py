#!/usr/bin/env python3
"""Deterministic Russian voice-command parser for the Panadonik Voice prototype.

Pure reference implementation for the future Java port: no LLM, no shell,
no network. parse() always returns a structured dict; unknown speech returns
{"action": "unknown"} and must never be executed.
"""
import re

_NUMBERS = {
    "ноль": 0, "один": 1, "два": 2, "три": 3, "четыре": 4, "пять": 5,
    "шесть": 6, "семь": 7, "восемь": 8, "девять": 9, "десять": 10,
    "двадцать": 20, "тридцать": 30, "сорок": 40, "пятьдесят": 50,
    "шестьдесят": 60, "семьдесят": 70, "восемьдесят": 80, "девяносто": 90, "сто": 100,
}

_APP_ALIASES = {
    "ютуб": "org.tvbox.panadoniktube", "ютьюб": "org.tvbox.panadoniktube",
    "youtube": "org.tvbox.panadoniktube",
    "настройки": "com.android.tv.settings", "settings": "com.android.tv.settings",
    "каналы": "org.tvbox.iptv", "тв": "org.tvbox.iptv", "iptv": "org.tvbox.iptv",
    "файлы": "org.tvbox.files",
    "торрент": "ru.yourok.torrserve", "torrserver": "ru.yourok.torrserve",
    "диагностика": "org.tvbox.clean", "производительность": "org.tvbox.clean",
    "питание": "org.tvbox.power",
}


def normalize(text):
    if not text:
        return ""
    t = text.strip().lower().replace("ё", "е")
    t = re.sub(r"[^\w\s]", " ", t, flags=re.UNICODE)
    return re.sub(r"\s+", " ", t).strip()


def _number(word):
    if word.isdigit():
        return int(word)
    return _NUMBERS.get(word)


def parse(text):
    """Map a recognized Russian command to a safe structured action."""
    t = normalize(text)
    if not t:
        return {"action": "unknown"}

    m = re.search(r"(?:громкость|уровень звука)\s+(\w+)", t)
    if m:
        n = _number(m.group(1))
        if n is not None and 0 <= n <= 100:
            return {"action": "volume", "level": n}
    if re.search(r"\b(громче|увеличь (громкость|звук))\b", t):
        return {"action": "volume_up"}
    if re.search(r"\b(тише|уменьши (громкость|звук)|приглуши)\b", t):
        return {"action": "volume_down"}
    if re.search(r"\b(звук (выключи|выкл)|выключи звук|без звука|мут)\b", t):
        return {"action": "mute"}
    if re.search(r"\b(звук включи|включи звук|звук вкл)\b", t):
        return {"action": "unmute"}

    if re.search(r"\b(пауза|приостанови|стоп пауза)\b", t):
        return {"action": "pause"}
    if re.search(r"\b(продолжи|плей|воспроизведи|дальше)\b", t):
        return {"action": "play"}
    if re.search(r"\b(стоп|останови)\b", t):
        return {"action": "stop"}

    if re.search(r"\b(следующий канал|канал вперед|канал вниз|вперед по каналам)\b", t):
        return {"action": "next_channel"}
    if re.search(r"\b(предыдущий канал|канал назад|канал вверх|назад по каналам)\b", t):
        return {"action": "prev_channel"}

    m = re.search(r"\b(?:канал|включи канал|найди канал|покажи канал|переключи на канал)\s+(.+)$", t)
    if m and m.group(1).strip():
        return {"action": "play_channel", "query": m.group(1).strip()}

    m = re.search(r"\b(?:открой|запусти|включи)\s+(.+)$", t)
    if m:
        name = m.group(1).strip()
        if name in _APP_ALIASES:
            return {"action": "launch_app", "package": _APP_ALIASES[name]}
        return {"action": "search", "query": name}

    return {"action": "unknown"}
