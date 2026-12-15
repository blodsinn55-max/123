import base64, io, json, re, zipfile
from pathlib import Path

source = base64.b64decode(Path("resourcepack/source_pack.zip.b64").read_text().strip())
out = Path("dist/Lissachatina_Fulica_EMF_1.21.1.zip")
out.parent.mkdir(parents=True, exist_ok=True)

with zipfile.ZipFile(io.BytesIO(source)) as original:
    files = {name: original.read(name) for name in original.namelist()}

old_path = "assets/minecraft/optifine/cem/armadillo.jem"
model = json.loads(files[old_path])
snail_path = "assets/minecraft/optifine/cem/armadillo2.jem"
model["texture"] = "textures/entity/snail.png"

# Hide the vanilla armadillo head; the snail's head remains in its custom body hierarchy.
for part in model.get("models", []):
    if part.get("part") == "head":
        part["boxes"] = []
        part["submodels"] = []

# Move the complete snail root slightly down and forward.
body = next(part for part in model["models"] if part.get("part") == "body")
body["translate"] = [0, -1, -1]

# Slow every existing animation loop to half speed.
for animation in model.get("animations", []):
    for key, expression in list(animation.items()):
        animation[key] = re.sub(
            r"time\s*/\s*(\d+(?:\.\d+)?)",
            lambda match: f"time / {float(match.group(1)) * 2:.6f}",
            expression,
        )

# Base model file required by EMF for numbered variants; vanilla remains the default.
files[old_path] = json.dumps({"models": []}, indent=2).encode()
files[snail_path] = json.dumps(model, indent=2).encode()
files["assets/minecraft/optifine/cem/armadillo.properties"] = (
    "# Use the snail model only for armadillos named exactly 'snail'.\n"
    "models.1=2\n"
    "name.1=snail\n"
).encode()

# A dedicated texture prevents ordinary armadillos from inheriting the snail texture.
old_texture = "assets/minecraft/textures/entity/armadillo.png"
if old_texture in files:
    files["assets/minecraft/textures/entity/snail.png"] = files.pop(old_texture)

with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as result:
    for name, content in files.items():
        result.writestr(name, content)

with zipfile.ZipFile(out) as check:
    names = set(check.namelist())
    assert snail_path in names
    assert "assets/minecraft/optifine/cem/armadillo.properties" in names
    assert "assets/minecraft/textures/entity/snail.png" in names
    assert old_texture not in names
    json.loads(check.read(snail_path))
print(f"Created and validated {out}")
