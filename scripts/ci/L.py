# The app's label for an English key in a language (store screenshots)
import json, re, sys
lang, key = sys.argv[1], sys.argv[2]
if lang == 'en':
    print(key)
elif lang == 'ko':
    src = ''
    for f in ('I18n.kt', 'I18nEffects.kt'):
        try: src += open('android-native/app/src/main/java/app/concat/editor/' + f, encoding='utf-8').read()
        except OSError: pass
    ko = {}
    for m in re.finditer(r'^\s*"((?:[^"\\]|\\.)*)"\s+to\s+"((?:[^"\\]|\\.)*)"', src, re.M): ko.setdefault(m.group(1), m.group(2))
    print(ko.get(key, key))
else:
    print(json.load(open(f'android-native/app/src/main/resources/i18n/{lang}.json', encoding='utf-8')).get(key, key))
