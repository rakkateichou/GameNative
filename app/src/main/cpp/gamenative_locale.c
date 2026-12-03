/*
 * Bionic knows only the "C" and "C.UTF-8" locales, so its setlocale() refuses
 * any other name and returns NULL.  Wine's ntdll picks the Windows locale and
 * the ANSI code page from the name setlocale() reports back
 * (setlocale(LC_ALL, ""), then setlocale(LC_CTYPE, NULL)), so a container whose
 * language is, say, Russian (LC_ALL=ru_RU.utf8) still runs as en-US with code
 * page 1252, and non-Unicode games get '?' for every Cyrillic letter.
 *
 * This shim keeps the name that was asked for: when bionic refuses a
 * well-formed locale name, the category is set to C.UTF-8 (all bionic can do)
 * and the requested name is returned, and reported by later queries.  Names
 * bionic accepts behave exactly as before.
 *
 * This shim is preloaded for every bionic launch.
 */

#define _GNU_SOURCE

#include <dlfcn.h>
#include <locale.h>
#include <stdlib.h>
#include <string.h>

#define NAME_MAX_LEN 64

static char *(*real_setlocale)(int, const char *);

/* The name kept for each category (LC_CTYPE .. LC_IDENTIFICATION), empty when bionic's own answer stands. */
static char kept[LC_IDENTIFICATION + 1][NAME_MAX_LEN];

static int is_category(int category)
{
    return category >= 0 && category <= LC_IDENTIFICATION && category != LC_ALL;
}

static const char *category_env_name(int category)
{
    switch (category) {
    case LC_CTYPE: return "LC_CTYPE";
    case LC_NUMERIC: return "LC_NUMERIC";
    case LC_TIME: return "LC_TIME";
    case LC_COLLATE: return "LC_COLLATE";
    case LC_MONETARY: return "LC_MONETARY";
    case LC_MESSAGES: return "LC_MESSAGES";
    case LC_PAPER: return "LC_PAPER";
    case LC_NAME: return "LC_NAME";
    case LC_ADDRESS: return "LC_ADDRESS";
    case LC_TELEPHONE: return "LC_TELEPHONE";
    case LC_MEASUREMENT: return "LC_MEASUREMENT";
    case LC_IDENTIFICATION: return "LC_IDENTIFICATION";
    default: return NULL;
    }
}

static const char *env_value(const char *name)
{
    const char *value = name ? getenv(name) : NULL;
    return value && *value ? value : NULL;
}

/* What setlocale(category, "") means (POSIX): LC_ALL, then LC_<category>, then LANG; "" (bionic's default,
 * C.UTF-8) when none is set. */
static const char *name_from_environment(int category)
{
    const char *value = env_value("LC_ALL");
    if (!value && category != LC_ALL) value = env_value(category_env_name(category));
    if (!value) value = env_value("LANG");
    return value ? value : "";
}

/* language[_TERRITORY][.codeset][@modifier], e.g. ru_RU.utf8 or sr_RS@latin. */
static int is_locale_name(const char *name)
{
    size_t len = strlen(name);
    if (len < 2 || len >= NAME_MAX_LEN) return 0;
    if (name[0] < 'a' || name[0] > 'z' || name[1] < 'a' || name[1] > 'z') return 0;
    for (size_t i = 0; i < len; i++) {
        char c = name[i];
        int ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' ||
                 c == '.' || c == '@' || c == '-';
        if (!ok) return 0;
    }
    return 1;
}

static void keep(int category, const char *name)
{
    if (category == LC_ALL) {
        for (int c = 0; c <= LC_IDENTIFICATION; c++)
            if (is_category(c)) keep(c, name);
        return;
    }
    if (!is_category(category)) return;
    if (name) {
        strncpy(kept[category], name, NAME_MAX_LEN - 1);
        kept[category][NAME_MAX_LEN - 1] = 0;
    } else {
        kept[category][0] = 0;
    }
}

static const char *kept_name(int category)
{
    if (category == LC_ALL) category = LC_CTYPE;
    return is_category(category) && kept[category][0] ? kept[category] : NULL;
}

char *setlocale(int category, const char *locale)
{
    if (!real_setlocale) real_setlocale = (char *(*)(int, const char *))dlsym(RTLD_NEXT, "setlocale");
    if (!real_setlocale) return NULL;
    if (category != LC_ALL && !is_category(category)) return real_setlocale(category, locale);

    if (!locale) {
        const char *name = kept_name(category);
        return name ? (char *)name : real_setlocale(category, NULL);
    }

    /* Bionic takes "" as "C" without looking at the environment: resolve it here, each category on its own. */
    if (!*locale) {
        if (category == LC_ALL) {
            for (int c = 0; c <= LC_IDENTIFICATION; c++)
                if (is_category(c)) setlocale(c, "");
            return setlocale(LC_ALL, NULL);
        }
        locale = name_from_environment(category);
    }

    char *result = real_setlocale(category, locale);
    if (result) {
        keep(category, NULL);
        return result;
    }
    if (!is_locale_name(locale) || !real_setlocale(category, "C.UTF-8")) return NULL;
    keep(category, locale);
    return (char *)kept_name(category);
}
