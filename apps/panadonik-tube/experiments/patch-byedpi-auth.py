#!/usr/bin/env python3
"""Add opt-in RFC 1929 authentication to the pinned ByeDPI SOCKS5 listener."""
import argparse
from pathlib import Path
import subprocess

SOURCE_SHA = "7efde1b1296eaaa187b70e951894dde17527489c"


def replace_once(text, old, new, name):
    if text.count(old) != 1:
        raise ValueError("Pinned ByeDPI context mismatch: " + name)
    return text.replace(old, new, 1)


def edit(root, filename, changes):
    path = root / filename
    text = path.read_text()
    for old, new, label in changes:
        text = replace_once(text, old, new, label)
    path.write_text(text)


def apply(root):
    root = root.resolve()
    sha = subprocess.check_output(["git", "-C", str(root), "rev-parse", "HEAD"], text=True).strip()
    if sha != SOURCE_SHA:
        raise ValueError("Unexpected ByeDPI revision")
    edit(root, "params.h", [("    bool transparent;\n", "    bool transparent;\n    const char *socks5_user;\n    const char *socks5_pass;\n", "params credentials")])
    edit(root, "proxy.h", [("#define S_AUTH_NONE 0x00\n", "#define S_AUTH_NONE 0x00\n#define S_AUTH_USERPASS 0x02\n", "SOCKS method")])
    edit(root, "conev.h", [("#define FLAG_HTTP 8\n", "#define FLAG_HTTP 8\n#define FLAG_S5_AUTH 16\n#define FLAG_S5_GREETING 32\n", "SOCKS auth state"), ("    int flag;\n", "    int flag;\n    unsigned char socks_auth_buffer[512];\n    size_t socks_auth_length;\n", "SOCKS auth buffer")])
    edit(root, "main.c", [
        ('    "    -p, --port <num>          Listening port, default 1080\\n"\n', '    "    -p, --port <num>          Listening port, default 1080\\n"\n    "        --socks5-user <str>   Require SOCKS5 username/password authentication\\n"\n    "        --socks5-pass <str>   Require SOCKS5 username/password authentication\\n"\n', "help"),
        ('    {"port",          1, 0, \'p\'},\n', '    {"port",          1, 0, \'p\'},\n    {"socks5-user",   1, 0, 1000},\n    {"socks5-pass",   1, 0, 1001},\n', "arguments"),
        ("        case 'h':\n            printf(help_text);", "        case 1000:\n            params.socks5_user = optarg;\n            break;\n        case 1001:\n            params.socks5_pass = optarg;\n            break;\n        case 'h':\n            printf(help_text);", "argument parser"),
        ('    if (invalid) {\n        fprintf(stderr, "invalid value: -%c %s\\n", rez, optarg);', '    if ((!params.socks5_user) != (!params.socks5_pass) || (params.socks5_user && (!*params.socks5_user || !*params.socks5_pass || strlen(params.socks5_user) > 255 || strlen(params.socks5_pass) > 255))) invalid = 1;\n    if (invalid) {\n        fprintf(stderr, "invalid value: -%c %s\\n", rez, optarg);', "argument validation")])
    edit(root, "proxy.c", [
        ('''static int auth_socks5(int fd, const char *buffer, ssize_t n)
{
    if (n <= 2 || (uint8_t)buffer[1] != (n - 2)) {
        return -1;
    }
    uint8_t c = S_AUTH_BAD;
    for (long i = 2; i < n; i++)
        if (buffer[i] == S_AUTH_NONE) {
            c = S_AUTH_NONE;
            break;
        }
    uint8_t a[2] = { S_VER5, c };
    if (send(fd, (char *)a, sizeof(a), 0) < 0) {
        uniperror("send");
        return -1;
    }
    return c != S_AUTH_BAD ? 0 : -1;
}
''', '''static int auth_socks5(struct eval *val, const char *buffer, ssize_t n)
{
    if (n < 1 || (size_t)n > sizeof(val->socks_auth_buffer) - val->socks_auth_length) return -1;
    memcpy(val->socks_auth_buffer + val->socks_auth_length, buffer, (size_t)n);
    val->socks_auth_length += (size_t)n;
    if (val->socks_auth_length < 2) return 0;
    size_t expected = 2 + val->socks_auth_buffer[1];
    if (expected <= 2 || expected > sizeof(val->socks_auth_buffer)) return -1;
    if (val->socks_auth_length < expected) return 0;
    if (val->socks_auth_length != expected || val->socks_auth_buffer[0] != S_VER5) return -1;
    uint8_t required = params.socks5_user ? S_AUTH_USERPASS : S_AUTH_NONE;
    uint8_t c = S_AUTH_BAD;
    for (size_t i = 2; i < expected; i++)
        if (val->socks_auth_buffer[i] == required) c = required;
    uint8_t a[2] = { S_VER5, c };
    if (send(val->fd, (char *)a, sizeof(a), 0) != sizeof(a)) return -1;
    val->socks_auth_length = 0;
    if (c == S_AUTH_USERPASS) return 2;
    return c == S_AUTH_NONE ? 1 : -1;
}

static int auth_socks5_credentials(struct eval *val, const char *buffer, ssize_t n)
{
    if (n < 1 || (size_t)n > sizeof(val->socks_auth_buffer) - val->socks_auth_length) return -1;
    memcpy(val->socks_auth_buffer + val->socks_auth_length, buffer, (size_t)n);
    val->socks_auth_length += (size_t)n;
    if (val->socks_auth_length < 2) return 0;
    size_t user_len = val->socks_auth_buffer[1];
    if (!user_len) return -1;
    size_t pass_pos = 2 + user_len;
    if (val->socks_auth_length <= pass_pos) return 0;
    size_t pass_len = val->socks_auth_buffer[pass_pos];
    if (!pass_len) return -1;
    size_t expected = pass_pos + 1 + pass_len;
    if (expected > sizeof(val->socks_auth_buffer)) return -1;
    if (val->socks_auth_length < expected) return 0;
    if (val->socks_auth_length != expected || val->socks_auth_buffer[0] != 1) return -1;
    size_t configured_user = strlen(params.socks5_user), configured_pass = strlen(params.socks5_pass);
    size_t user_count = user_len > configured_user ? user_len : configured_user;
    size_t pass_count = pass_len > configured_pass ? pass_len : configured_pass;
    unsigned int user_diff = (unsigned int)(user_len ^ configured_user);
    unsigned int pass_diff = (unsigned int)(pass_len ^ configured_pass);
    for (size_t i = 0; i < user_count; i++) {
        unsigned char got = i < user_len ? val->socks_auth_buffer[2 + i] : 0;
        unsigned char want = i < configured_user ? (unsigned char)params.socks5_user[i] : 0;
        user_diff |= got ^ want;
    }
    size_t pass_start = pass_pos + 1;
    for (size_t i = 0; i < pass_count; i++) {
        unsigned char got = i < pass_len ? val->socks_auth_buffer[pass_start + i] : 0;
        unsigned char want = i < configured_pass ? (unsigned char)params.socks5_pass[i] : 0;
        pass_diff |= got ^ want;
    }
    uint8_t reply[2] = {1, (user_diff | pass_diff) == 0 ? 0 : 1};
    if (send(val->fd, (char *)reply, sizeof(reply), 0) != sizeof(reply)) return -1;
    return reply[1] == 0 ? 1 : -1;
}
''', "SOCKS authentication"),
        ("    int error = 0;\n    \n    if (*buff->data == S_VER5) {\n", "    int error = 0;\n\n    if (val->flag == FLAG_S5_AUTH) {\n        int result = auth_socks5_credentials(val, buff->data, n);\n        if (result < 0) return -1;\n        if (result > 0) { val->flag = FLAG_S5; val->socks_auth_length = 0; }\n        return 0;\n    }\n    if (val->flag == FLAG_S5_GREETING) {\n        int result = auth_socks5(val, buff->data, n);\n        if (result < 0) return -1;\n        if (result > 0) val->flag = result == 2 ? FLAG_S5_AUTH : FLAG_S5;\n        return 0;\n    }\n\n    if (*buff->data == S_VER5) {\n", "SOCKS auth state"),
        ("            if (auth_socks5(val->fd, buff->data, n)) {\n                return -1;\n            }\n            val->flag = FLAG_S5;\n            return 0;", "            int auth = auth_socks5(val, buff->data, n);\n            if (auth < 0) return -1;\n            if (auth == 0) val->flag = FLAG_S5_GREETING;\n            else val->flag = auth == 2 ? FLAG_S5_AUTH : FLAG_S5;\n            return 0;", "SOCKS method negotiation")])


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    apply(parser.parse_args().source)
