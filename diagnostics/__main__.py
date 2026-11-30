import argparse
import json
import math
from datetime import datetime
from pathlib import Path


def metric(report, key, minimum=None, maximum=None):
    value = report[key]
    if value is None:
        return None
    if (type(value) not in (int, float) or not math.isfinite(value)
            or (minimum is not None and value < minimum)
            or (maximum is not None and value > maximum)):
        raise ValueError(f"{key}: valor inválido")
    return value


def storage_warning(storage):
    if storage is None:
        return None
    if not isinstance(storage, dict):
        raise ValueError("storage: objeto esperado")
    total = storage["total_bytes"]
    available = storage["available_bytes"]
    if type(total) is not int or type(available) is not int or not 0 <= available <= total or total <= 0:
        raise ValueError("storage: capacidade inválida")
    return available * 10 < total


def analyze(report):
    """Valida o JSON exportado e resume os alertas para uso no terminal ou no Docker."""
    if not isinstance(report, dict) or type(report.get("schema_version")) is not int or report["schema_version"] != 1:
        raise ValueError("Versão de relatório incompatível")
    stamp = report["captured_at"]
    if not isinstance(stamp, str) or datetime.fromisoformat(stamp).utcoffset() is None:
        raise ValueError("captured_at: horário com fuso esperado")
    memory = report["low_memory"]
    if memory is not None and type(memory) is not bool:
        raise ValueError("low_memory: booleano esperado")
    level = metric(report, "battery_percent", 0, 100)
    temperature = metric(report, "battery_temperature_c")

    warnings = {
        "ram": memory,
        "storage": storage_warning(report["storage"]),
        "battery": None if level is None else level <= 15,
        "battery_temperature": None if temperature is None else temperature >= 45,
    }
    findings = {
        name: "UNAVAILABLE" if warning is None else "ATTENTION" if warning else "NORMAL"
        for name, warning in warnings.items()
    }
    return {
        "captured_at": stamp,
        "findings": findings,
        "attention_count": sum(status == "ATTENTION" for status in findings.values()),
        "unavailable_count": sum(status == "UNAVAILABLE" for status in findings.values()),
    }


def main():
    parser = argparse.ArgumentParser(description="Analisa um relatório JSON exportado pelo Pulso.")
    parser.add_argument("report", type=Path)
    args = parser.parse_args()
    try:
        with args.report.open(encoding="utf-8-sig") as source:
            result = analyze(json.load(source))
    except (OSError, ValueError, KeyError, OverflowError) as error:
        parser.exit(2, f"Relatório inválido ou inacessível: {error}\n")
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
