import base64, io, json, re, zipfile
from pathlib import Path

source = base64.b64decode(Path("resourcepack/source_pack.zip.b64").read_text().strip())
out = Path("dist/Lissachatina_Fulica_EMF_1.21.1.zip")
out.parent.mkdir(parents=True, exist_ok=True)

with zipfile.ZipFile(io.BytesIO(source)) as original:
    files = {name: original.read(name) for name in original.namelist()}

jem_path = "assets/minecraft/optifine/cem/armadillo.jem"
model = json.loads(files[jem_path])

# Hide the vanilla armadillo head; the snail's own head remains part of the body model.
for part in model.get("models", []):
    if part.get("part") == "head":
        part["scale"] = 0

# Slightly lower and move the snail forward.
body = next(part for part in model["models"] if part.get("part") == "body")
body["translate"] = [0, -1, -1]

# Slow all existing animation loops to half speed without removing their motion.
for animation in model.get("animations", []):
    for key, expression in list(animation.items()):
        animation[key] = re.sub(
            r"time\\s*/\\s*(\\d+(?:\\.\\d+)?)",
            lambda match: f"time / {float(match.group(1)) * 2:.6f}",
            expression
        )

files[jem_path] = json.dumps(model, indent=2).encode("utf-8")
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as result:
    for name, content in files.items():
        result.writestr(name, content)

print(f"Created {out}")
