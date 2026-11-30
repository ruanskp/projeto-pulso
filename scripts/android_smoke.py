"""Instala o APK e verifica a atividade no dispositivo indicado pelo ADB."""

import argparse
import os
from pathlib import Path
import subprocess
from uuid import uuid4


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--serial", help="Serial listado por adb devices")
    parser.add_argument("--adb", default="adb")
    args = parser.parse_args()
    if not args.apk.is_file():
        parser.error(f"APK não encontrado: {args.apk}")

    prefix = [args.adb] + (["-s", args.serial] if args.serial else [])

    def adb(*command):
        return subprocess.check_output(prefix + list(command), encoding="utf-8", timeout=60).strip()

    app = "br.dev.pulso"
    try:
        if adb("get-state") != "device":
            parser.exit(1, "ADB não encontrou um dispositivo autorizado.\n")
        adb("install", "-r", os.fspath(args.apk))
        # Start with a fresh task even if the system file picker was open.
        result = adb("shell", "am", "start", "-S", "-W", "-f", "0x10008000", "-n", f"{app}/.MainActivity")
        if "Status: ok" not in result:
            parser.exit(1, f"A atividade não iniciou: {result}\n")
        ui_path = f"/data/local/tmp/pulso-smoke-{uuid4().hex}.xml"
        try:
            adb("shell", "uiautomator", "dump", ui_path)
            ui = adb("shell", "cat", ui_path)
            if 'text="Memória RAM"' not in ui or 'text="Armazenamento interno"' not in ui:
                parser.exit(1, "A tela de hardware não apareceu. Desbloqueie o dispositivo antes do teste.\n")
        finally:
            adb("shell", "rm", "-f", ui_path)
    except (OSError, UnicodeError, subprocess.SubprocessError) as error:
        parser.exit(1, f"Falha no ADB: {error}\n")
    print("APK instalado e painel de hardware exibido.")


if __name__ == "__main__":
    main()
