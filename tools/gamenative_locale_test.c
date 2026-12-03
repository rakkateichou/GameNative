/*
 * Test for the locale shim (app/src/main/cpp/gamenative_locale.c), run on an Android device by
 * tools/test-gamenative-locale.sh: with the shim preloaded every check passes; without it bionic's setlocale()
 * reports "C" for a Russian container and the first check fails, as Wine sees it.
 */

#include <locale.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int failures;

static void expect(const char *what, const char *got, const char *want)
{
    int ok = want ? got && strcmp(got, want) == 0 : got == NULL;
    printf("%s %s: got %s, want %s\n", ok ? "ok  " : "FAIL", what, got ? got : "NULL", want ? want : "NULL");
    if (!ok) failures++;
}

static void clear_env(void)
{
    unsetenv("LC_ALL");
    unsetenv("LC_CTYPE");
    unsetenv("LC_MESSAGES");
    unsetenv("LANG");
}

int main(void)
{
    /* What Wine's ntdll does in a container whose language is Russian. */
    clear_env();
    setenv("LC_ALL", "ru_RU.utf8", 1);
    expect("LC_ALL=ru_RU.utf8: setlocale(LC_ALL, \"\") succeeds", setlocale(LC_ALL, "") ? "yes" : "no", "yes");
    expect("LC_ALL=ru_RU.utf8: LC_CTYPE", setlocale(LC_CTYPE, NULL), "ru_RU.utf8");
    expect("LC_ALL=ru_RU.utf8: LC_MESSAGES", setlocale(LC_MESSAGES, NULL), "ru_RU.utf8");

    /* Without LC_ALL each category comes from its own variable, then LANG. */
    clear_env();
    setenv("LANG", "de_DE.UTF-8", 1);
    setenv("LC_MESSAGES", "ja_JP.utf8", 1);
    setlocale(LC_ALL, "");
    expect("LANG=de_DE.UTF-8: LC_CTYPE", setlocale(LC_CTYPE, NULL), "de_DE.UTF-8");
    expect("LC_MESSAGES=ja_JP.utf8: LC_MESSAGES", setlocale(LC_MESSAGES, NULL), "ja_JP.utf8");

    /* Names bionic knows keep bionic's own answer, and replace a kept name. */
    expect("setlocale(LC_ALL, \"C\")", setlocale(LC_ALL, "C"), "C");
    expect("LC_CTYPE after \"C\"", setlocale(LC_CTYPE, NULL), "C");
    expect("setlocale(LC_CTYPE, \"C.UTF-8\")", setlocale(LC_CTYPE, "C.UTF-8"), "C.UTF-8");

    /* No environment at all keeps bionic's default, C.UTF-8 (not plain C, which isn't UTF-8 in bionic). */
    clear_env();
    expect("no environment: setlocale(LC_ALL, \"\")", setlocale(LC_ALL, ""), "C.UTF-8");
    expect("no environment: LC_CTYPE", setlocale(LC_CTYPE, NULL), "C.UTF-8");

    /* Anything that isn't a locale name is still refused. */
    expect("setlocale(LC_ALL, \"../etc\")", setlocale(LC_ALL, "../etc"), NULL);
    expect("setlocale(LC_ALL, \"x\")", setlocale(LC_ALL, "x"), NULL);

    printf("%s\n", failures ? "FAILED" : "PASSED");
    return failures ? 1 : 0;
}
