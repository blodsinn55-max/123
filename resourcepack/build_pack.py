import base64, io, json, re, zipfile
from pathlib import Path

source = base64.b64decode(Path("resourcepack/source_pack.zip.b64").read_text().strip())
out = Path("dist/Lissachatina_Fulica_EMF_1.21.1.zip")
out.parent.mkdir(parents=True, exist_ok=True)

with zipfile.ZipFile(io.BytesIO(source)) as original:
    files = {name: original.read(name) for name in original.namelist()}

base_path = "assets/minecraft/optifine/cem/armadillo.jem"
snail_path = "assets/minecraft/optifine/cem/armadillo2.jem"
model = json.loads(files[base_path])

# The snail model is an alternative model, not the default armadillo model.
# Do not create an empty armadillo.jem: with EMF's base-model requirement disabled,
# armadillo2.jem is selected only for entities whose custom name is exactly "snail".
model["texture"] = "textures/entity/snail.png"

# Hide the vanilla armadillo head part.
for part in model.get("models", []):
    if part.get("part") == "head":
        part["boxes"] = []
        part["submodels"] = []
        part["scale"] = 0

# Remove the snail head assembly (head, eyes, and antennae), keeping shell and foot.
body = next(part for part in model["models"] if part.get("part") == "body")
root = next(part for part in body.get("submodels", []) if part.get("id") == "root")
root["submodels"] = [
    child for child in root.get("submodels", [])
    if child.get("id") != "head"
]

# Move the complete snail model forward and slightly downward.
body = next(part for part in model["models"] if part.get("part") == "body")
body["translate"] = [0, 2, -5]

# Slow all existing animation time loops to half speed.
for animation in model.get("animations", []):
    for key, expression in list(animation.items()):
        animation[key] = re.sub(
            r"time\s*/\s*(\d+(?:\.\d+)?)",
            lambda match: f"time / {float(match.group(1)) * 2:.6f}",
            expression,
        )

# Remove the default override. EMF will use vanilla for unmatching armadillos.
files.pop(base_path, None)
files[snail_path] = json.dumps(model, indent=2).encode("utf-8")
files["assets/minecraft/optifine/cem/armadillo.properties"] = (
    "# Apply the snail model only to armadillos named exactly 'snail'.\n"
    "models.1=2\n"
    "name.1=snail\n"
).encode()

# Keep the custom snail texture under its own name.
old_texture = "assets/minecraft/textures/entity/armadillo.png"
if old_texture in files:
    files["assets/minecraft/textures/entity/snail.png"] = files.pop(old_texture)

with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as result:
    for name, content in files.items():
        result.writestr(name, content)

with zipfile.ZipFile(out) as check:
    names = set(check.namelist())
    assert base_path not in names, "No empty base model must be shipped"
    assert snail_path in names
    assert "assets/minecraft/optifine/cem/armadillo.properties" in names
    assert "assets/minecraft/textures/entity/snail.png" in names
    parsed = json.loads(check.read(snail_path))
    assert parsed.get("models")
    expressions = [e for a in parsed.get("animations", []) for e in a.values()]
    assert any("time / 88.333200" in e or "time / 160.000000" in e for e in expressions)
print(f"Created and validated {out}")
