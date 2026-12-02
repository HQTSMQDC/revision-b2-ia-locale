"""Contrôle convertir_base contre Python, sans modèle ni Ollama."""
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "scripts"))
from agent_rag import convertir_base  # noqa: E402

FORMATS = {2: "b", 8: "o", 10: "d", 16: "X"}

hasard = random.Random(1)
for _ in range(5000):
    n, depart, arrivee = hasard.randrange(0, 1 << 24), hasard.choice(list(FORMATS)), hasard.choice(list(FORMATS))
    obtenu = convertir_base(format(n, FORMATS[depart]), depart, arrivee).splitlines()[0].split(" = ")[1].split()[0]
    assert obtenu == format(n, FORMATS[arrivee]), (n, depart, arrivee, obtenu)

for nombre, base in (("12", 2), ("-5", 10), ("", 16), ("G1", 16)):
    assert convertir_base(nombre, base, 10).startswith("Erreur"), (nombre, base)

print("OK : 5000 conversions justes, entrées invalides refusées")
