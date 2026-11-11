#!/usr/bin/env python3
"""The app's texts in its six languages, in one table: run it to write res/values*/strings.xml.

Every text shown in the app comes from here. Rules (see CHANTIER.md §0): written for anyone who
opens the app (no history, no jargon), lower case for rows as in the other Reader's apps.
"""
from pathlib import Path

LANGS = ["en", "fr", "de", "es", "pt", "ru"]

T = {
    "share_target": {
        "en": "Edit with Reader's Video Editor",
        "fr": "Monter avec Reader's Video Editor",
        "de": "Mit Reader's Video Editor schneiden",
        "es": "Montar con Reader's Video Editor",
        "pt": "Editar com Reader's Video Editor",
        "ru": "Монтировать в Reader's Video Editor",
    },
    "action_ok": {
        "en": 'ok',
        "fr": 'ok',
        "de": 'ok',
        "es": 'ok',
        "pt": 'ok',
        "ru": 'ок',
    },
    "action_cancel": {
        "en": 'cancel',
        "fr": 'annuler',
        "de": 'abbrechen',
        "es": 'cancelar',
        "pt": 'cancelar',
        "ru": 'отмена',
    },
    "today": {
        "en": 'today',
        "fr": "aujourd'hui",
        "de": 'heute',
        "es": 'hoy',
        "pt": 'hoje',
        "ru": 'сегодня',
    },
    "yesterday": {
        "en": 'yesterday',
        "fr": 'hier',
        "de": 'gestern',
        "es": 'ayer',
        "pt": 'ontem',
        "ru": 'вчера',
    },
    "theme_dark": {
        "en": 'white on black',
        "fr": 'blanc sur noir',
        "de": 'weiss auf schwarz',
        "es": 'blanco sobre negro',
        "pt": 'branco sobre preto',
        "ru": 'белое на чёрном',
    },
    "theme_light": {
        "en": 'black on white',
        "fr": 'noir sur blanc',
        "de": 'schwarz auf weiss',
        "es": 'negro sobre blanco',
        "pt": 'preto sobre branco',
        "ru": 'чёрное на белом',
    },
    "theme_system": {
        "en": 'as the phone',
        "fr": 'comme le téléphone',
        "de": 'wie das Telefon',
        "es": 'como el teléfono',
        "pt": 'como o telefone',
        "ru": 'как телефон',
    },
    "theme_lavande": {
        "en": 'lavender',
        "fr": 'lavande',
        "de": 'Lavendel',
        "es": 'lavanda',
        "pt": 'lavanda',
        "ru": 'лаванда',
    },
    "theme_sauge": {
        "en": 'sage',
        "fr": 'sauge',
        "de": 'Salbei',
        "es": 'salvia',
        "pt": 'sálvia',
        "ru": 'шалфей',
    },
    "theme_nordique": {
        "en": 'nordic',
        "fr": 'nordique',
        "de": 'nordisch',
        "es": 'nórdico',
        "pt": 'nórdico',
        "ru": 'северный',
    },
    "theme_terracotta": {
        "en": 'terracotta',
        "fr": 'terracotta',
        "de": 'Terrakotta',
        "es": 'terracota',
        "pt": 'terracota',
        "ru": 'терракота',
    },
    "theme_coquette": {
        "en": 'coquette',
        "fr": 'coquette',
        "de": 'kokett',
        "es": 'coqueta',
        "pt": 'coquete',
        "ru": 'кокетка',
    },
    "theme_militante": {
        "en": 'activist',
        "fr": 'militante',
        "de": 'kämpferisch',
        "es": 'militante',
        "pt": 'militante',
        "ru": 'активистка',
    },
    "theme_torride": {
        "en": 'sultry',
        "fr": 'torride',
        "de": 'glühend',
        "es": 'tórrido',
        "pt": 'tórrido',
        "ru": 'знойный',
    },
    "theme_nature": {
        "en": 'nature',
        "fr": 'nature',
        "de": 'Natur',
        "es": 'naturaleza',
        "pt": 'natureza',
        "ru": 'природа',
    },
    "open_file": {
        "en": 'open a video',
        "fr": 'ouvrir une vidéo',
        "de": 'Video öffnen',
        "es": 'abrir un vídeo',
        "pt": 'abrir um vídeo',
        "ru": 'открыть видео',
    },
    "open_file_hint": {
        "en": 'or a sound recording',
        "fr": 'ou un enregistrement',
        "de": 'oder eine Tonaufnahme',
        "es": 'o una grabación de sonido',
        "pt": 'ou uma gravação de som',
        "ru": 'или аудиозапись',
    },
    "resume_header": {
        "en": 'pick up again',
        "fr": 'reprendre',
        "de": 'weitermachen',
        "es": 'retomar',
        "pt": 'retomar',
        "ru": 'продолжить',
    },
    "settings": {
        "en": 'settings',
        "fr": 'réglages',
        "de": 'Einstellungen',
        "es": 'ajustes',
        "pt": 'definições',
        "ru": 'настройки',
    },
    "state_new": {
        "en": 'not transcribed yet',
        "fr": 'pas encore transcrit',
        "de": 'noch nicht transkribiert',
        "es": 'aún sin transcribir',
        "pt": 'ainda não transcrito',
        "ru": 'ещё не расшифровано',
    },
    "state_working": {
        "en": 'transcribing, %1$d %%',
        "fr": 'transcription, %1$d %%',
        "de": 'Transkription, %1$d %%',
        "es": 'transcribiendo, %1$d %%',
        "pt": 'a transcrever, %1$d %%',
        "ru": 'расшифровка, %1$d %%',
    },
    "state_waiting": {
        "en": 'waiting',
        "fr": 'en attente',
        "de": 'wartet',
        "es": 'en espera',
        "pt": 'em espera',
        "ru": 'в очереди',
    },
    "state_stopped": {
        "en": 'stopped at %1$d %%',
        "fr": 'arrêté à %1$d %%',
        "de": 'angehalten bei %1$d %%',
        "es": 'detenido al %1$d %%',
        "pt": 'parado a %1$d %%',
        "ru": 'остановлено на %1$d %%',
    },
    "state_ready": {
        "en": 'ready',
        "fr": 'prêt',
        "de": 'bereit',
        "es": 'listo',
        "pt": 'pronto',
        "ru": 'готово',
    },
    "kind_video": {
        "en": 'video',
        "fr": 'vidéo',
        "de": 'Video',
        "es": 'vídeo',
        "pt": 'vídeo',
        "ru": 'видео',
    },
    "kind_sound": {
        "en": 'sound',
        "fr": 'son',
        "de": 'Ton',
        "es": 'sonido',
        "pt": 'som',
        "ru": 'звук',
    },
    "spoken_language": {
        "en": 'spoken language: %1$s',
        "fr": 'langue parlée : %1$s',
        "de": 'gesprochene Sprache: %1$s',
        "es": 'idioma hablado: %1$s',
        "pt": 'língua falada: %1$s',
        "ru": 'язык речи: %1$s',
    },
    "language_detect": {
        "en": 'to be detected',
        "fr": 'à détecter',
        "de": 'automatisch erkennen',
        "es": 'detectar',
        "pt": 'detetar',
        "ru": 'определить автоматически',
    },
    "spoken_language_title": {
        "en": 'Which language is spoken?',
        "fr": 'Quelle langue est parlée ?',
        "de": 'Welche Sprache wird gesprochen?',
        "es": '¿Qué idioma se habla?',
        "pt": 'Que língua é falada?',
        "ru": 'На каком языке говорят?',
    },
    "quality": {
        "en": 'quality: %1$s',
        "fr": 'qualité : %1$s',
        "de": 'Qualität: %1$s',
        "es": 'calidad: %1$s',
        "pt": 'qualidade: %1$s',
        "ru": 'качество: %1$s',
    },
    "quality_title": {
        "en": 'Transcription quality',
        "fr": 'Qualité de la transcription',
        "de": 'Qualität der Transkription',
        "es": 'Calidad de la transcripción',
        "pt": 'Qualidade da transcrição',
        "ru": 'Качество расшифровки',
    },
    "quality_normal": {
        "en": 'normal',
        "fr": 'normale',
        "de": 'normal',
        "es": 'normal',
        "pt": 'normal',
        "ru": 'обычное',
    },
    "quality_high": {
        "en": 'high',
        "fr": 'haute',
        "de": 'hoch',
        "es": 'alta',
        "pt": 'alta',
        "ru": 'высокое',
    },
    "quality_download": {
        "en": '%1$s to download, once',
        "fr": '%1$s à télécharger, une fois',
        "de": '%1$s einmal herunterzuladen',
        "es": '%1$s para descargar, una vez',
        "pt": '%1$s a transferir, uma vez',
        "ru": '%1$s загрузить один раз',
    },
    "quality_present": {
        "en": 'already on the phone',
        "fr": 'déjà sur le téléphone',
        "de": 'schon auf dem Telefon',
        "es": 'ya en el teléfono',
        "pt": 'já no telefone',
        "ru": 'уже на телефоне',
    },
    "quality_high_slow": {
        "en": '4× slower',
        "fr": '4× plus lente',
        "de": '4× langsamer',
        "es": '4× más lenta',
        "pt": '4× mais lenta',
        "ru": 'в 4 раза медленнее',
    },
    "quality_high_memory": {
        "en": 'needs 6 GB of memory',
        "fr": 'il faut 6 Go de mémoire',
        "de": 'braucht 6 GB Speicher',
        "es": 'necesita 6 GB de memoria',
        "pt": 'precisa de 6 GB de memória',
        "ru": 'нужно 6 ГБ памяти',
    },
    "transcribe": {
        "en": 'transcribe',
        "fr": 'transcrire',
        "de": 'transkribieren',
        "es": 'transcribir',
        "pt": 'transcrever',
        "ru": 'расшифровать',
    },
    "delete_project": {
        "en": 'delete this project',
        "fr": 'supprimer ce projet',
        "de": 'dieses Projekt löschen',
        "es": 'eliminar este proyecto',
        "pt": 'eliminar este projeto',
        "ru": 'удалить этот проект',
    },
    "delete_project_title": {
        "en": 'Delete this project?',
        "fr": 'Supprimer ce projet ?',
        "de": 'Dieses Projekt löschen?',
        "es": '¿Eliminar este proyecto?',
        "pt": 'Eliminar este projeto?',
        "ru": 'Удалить этот проект?',
    },
    "delete_project_copied": {
        "en": 'its copy of the file goes with it',
        "fr": 'sa copie du fichier part avec lui',
        "de": 'seine Kopie der Datei wird mitgelöscht',
        "es": 'su copia del archivo se va con él',
        "pt": 'a sua cópia do ficheiro vai com ele',
        "ru": 'его копия файла удаляется вместе с ним',
    },
    "delete": {
        "en": 'delete',
        "fr": 'supprimer',
        "de": 'löschen',
        "es": 'eliminar',
        "pt": 'eliminar',
        "ru": 'удалить',
    },
    "source_missing": {
        "en": 'the original file is no longer there',
        "fr": "le fichier d'origine n'est plus là",
        "de": 'die Originaldatei ist nicht mehr da',
        "es": 'el archivo original ya no está',
        "pt": 'o ficheiro original já não está lá',
        "ru": 'исходного файла больше нет',
    },
    "source_find": {
        "en": 'find it again',
        "fr": 'le retrouver',
        "de": 'wiederfinden',
        "es": 'volver a encontrarlo',
        "pt": 'voltar a encontrá-lo',
        "ru": 'найти его снова',
    },
    "source_other": {
        "en": 'This is not the same file: its length is different.',
        "fr": "Ce n'est pas le même fichier : sa durée est différente.",
        "de": 'Das ist nicht dieselbe Datei: Ihre Länge ist anders.',
        "es": 'No es el mismo archivo: su duración es distinta.',
        "pt": 'Não é o mesmo ficheiro: a duração é diferente.',
        "ru": 'Это другой файл: у него другая длительность.',
    },
    "error_not_media": {
        "en": 'This file cannot be read as a video or a sound recording.',
        "fr": 'Ce fichier ne se lit pas comme une vidéo ou un enregistrement.',
        "de": 'Diese Datei lässt sich nicht als Video oder Tonaufnahme lesen.',
        "es": 'Este archivo no se puede leer como vídeo ni como grabación.',
        "pt": 'Este ficheiro não pode ser lido como vídeo ou gravação.',
        "ru": 'Этот файл не читается как видео или аудиозапись.',
    },
    "error_no_sound": {
        "en": 'This file has no sound, so there is nothing to transcribe.',
        "fr": "Ce fichier n'a pas de son : il n'y a rien à transcrire.",
        "de": 'Diese Datei hat keinen Ton, es gibt nichts zu transkribieren.',
        "es": 'Este archivo no tiene sonido: no hay nada que transcribir.',
        "pt": 'Este ficheiro não tem som: não há nada para transcrever.',
        "ru": 'В этом файле нет звука — расшифровывать нечего.',
    },
    "error_not_readable": {
        "en": 'This file could not be opened.',
        "fr": "Ce fichier n'a pas pu être ouvert.",
        "de": 'Diese Datei konnte nicht geöffnet werden.',
        "es": 'No se pudo abrir este archivo.',
        "pt": 'Não foi possível abrir este ficheiro.',
        "ru": 'Не удалось открыть этот файл.',
    },
    "error_no_space": {
        "en": 'Not enough room on the phone: %1$s are needed.',
        "fr": 'Pas assez de place sur le téléphone : il faut %1$s.',
        "de": 'Nicht genug Platz auf dem Telefon: %1$s werden gebraucht.',
        "es": 'No hay espacio suficiente en el teléfono: hacen falta %1$s.',
        "pt": 'Não há espaço suficiente no telefone: são precisos %1$s.',
        "ru": 'Недостаточно места на телефоне: нужно %1$s.',
    },
    "copying": {
        "en": 'copying the file… %1$d %%',
        "fr": 'copie du fichier… %1$d %%',
        "de": 'Datei wird kopiert … %1$d %%',
        "es": 'copiando el archivo… %1$d %%',
        "pt": 'a copiar o ficheiro… %1$d %%',
        "ru": 'копирование файла… %1$d %%',
    },
    "opening": {
        "en": 'opening the file…',
        "fr": 'ouverture du fichier…',
        "de": 'Datei wird geöffnet …',
        "es": 'abriendo el archivo…',
        "pt": 'a abrir o ficheiro…',
        "ru": 'открытие файла…',
    },
    "stop": {
        "en": 'stop',
        "fr": 'arrêter',
        "de": 'anhalten',
        "es": 'detener',
        "pt": 'parar',
        "ru": 'остановить',
    },
    "size_mb": {
        "en": '%1$d MB',
        "fr": '%1$d Mo',
        "de": '%1$d MB',
        "es": '%1$d MB',
        "pt": '%1$d MB',
        "ru": '%1$d МБ',
    },
    "size_gb": {
        "en": '%1$.1f GB',
        "fr": '%1$.1f Go',
        "de": '%1$.1f GB',
        "es": '%1$.1f GB',
        "pt": '%1$.1f GB',
        "ru": '%1$.1f ГБ',
    },
    "delete_keeps_original": {
        "en": 'the original file stays where it is',
        "fr": "le fichier d'origine reste où il est",
        "de": 'die Originaldatei bleibt, wo sie ist',
        "es": 'el archivo original se queda donde está',
        "pt": 'o ficheiro original fica onde está',
        "ru": 'исходный файл остаётся на месте',
    },
}


def esc(v):
    v = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    v = v.replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"')
    if v.startswith("@") or v.startswith("?"):
        v = "\\" + v
    return v


def main():
    res = Path(__file__).resolve().parent.parent / "app/src/main/res"
    for lang in LANGS:
        d = res / ("values" if lang == "en" else "values-" + lang)
        d.mkdir(parents=True, exist_ok=True)
        lines = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- Written by tools/strings.py: edit the table there, not this file. -->", "<resources>"]
        if lang == "en":
            lines.append('    <string name="app_name" translatable="false">Reader\\\'s Video Editor</string>')
        for key, values in T.items():
            missing = [l for l in LANGS if l not in values]
            if missing:
                raise SystemExit(f"{key}: missing {missing}")
            lines.append(f'    <string name="{key}">{esc(values[lang])}</string>')
        lines += ["</resources>", ""]
        (d / "strings.xml").write_text("\n".join(lines), encoding="utf-8")
    print(f"{len(T)} texts in {len(LANGS)} languages")


if __name__ == "__main__":
    main()
