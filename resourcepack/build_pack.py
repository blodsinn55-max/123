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

# This is an alternative model selected only for armadillos named "snail".
model["texture"] = "textures/entity/snail.png"

# The vanilla armadillo head is split into several independently rendered parts.
# Replacing only "head" is insufficient: the muzzle/cube and ears can remain.
# Explicitly replace every vanilla head-related part with an empty model part.
hidden_parts = {
    "head",
    "cube",
    "left_ear",
    "right_ear",
    "left_ear_cube",
    "right_ear_cube",
}
found_parts = set()

for part in model.get("models", []):
    if part.get("part") in hidden_parts:
        found_parts.add(part["part"])
        part["attach"] = False
        part["boxes"] = []
        part["submodels"] = []
        part.pop("scale", None)
        part.pop("translate", None)

# Add any head-related parts that were absent from the original export.
for part_name in sorted(hidden_parts - found_parts):
    model.setdefault("models", []).append({
        "part": part_name,
        "id": f"hide_vanilla_{part_name}",
        "attach": False,
        "boxes": [],
        "submodels": [],
    })

# The remaining 3x2x3 block appears to be the vanilla armadillo body.
# First replace that vanilla body with an invisible part, then attach the
# complete snail model to the same body pivot as an additional model.
body = next(part for part in model["models"] if part.get("part") == "body")
body["translate"] = [0, 4, -5]
body["attach"] = True
body["id"] = "snail_body"

hidden_vanilla_body = {
    "part": "body",
    "id": "hide_vanilla_body",
    "attach": False,
    "scale": 0.0,
    "boxes": [],
    "submodels": [],
}
body_index = model["models"].index(body)
model["models"].insert(body_index, hidden_vanilla_body)

# Slow existing animation time loops to half speed.
for animation in model.get("animations", []):
    for key, expression in list(animation.items()):
        animation[key] = re.sub(
            r"time\s*/\s*(\d+(?:\.\d+)?)",
            lambda match: f"time / {float(match.group(1)) * 2:.6f}",
            expression,
        )

# Keep the custom snail model separate from the vanilla default model.
files.pop(base_path, None)
files[snail_path] = json.dumps(model, indent=2).encode("utf-8")
files["assets/minecraft/optifine/cem/armadillo.properties"] = (
    "# Apply the snail model only to armadillos named exactly 'snail'.\n"
    "models.1=2\n"
    "name.1=snail\n"
).encode()

old_texture = "assets/minecraft/textures/entity/armadillo.png"
if old_texture in files:
    files["assets/minecraft/textures/entity/snail.png"] = files.pop(old_texture)

with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as result:
    for name, content in files.items():
        result.writestr(name, content)

with zipfile.ZipFile(out) as check:
    names = set(check.namelist())
    assert base_path not in names
    assert snail_path in names
    assert "assets/minecraft/optifine/cem/armadillo.properties" in names
    assert "assets/minecraft/textures/entity/snail.png" in names
    parsed = json.loads(check.read(snail_path))
    parts = {p.get("part"): p for p in parsed.get("models", [])}
    for part_name in hidden_parts:
        assert part_name in parts, f"Missing hidden part: {part_name}"
        assert parts[part_name].get("attach") is False
        assert not parts[part_name].get("boxes")
        assert not parts[part_name].get("submodels")
    body_part = parts["body"]
    assert body_part.get("translate") == [0, 4, -5]
    body_root = next(p for p in body_part.get("submodels", []) if p.get("id") == "root")
    snail_head = next(p for p in body_root.get("submodels", []) if p.get("id") == "head")
    assert snail_head.get("boxes") and snail_head.get("submodels")
    expressions = [e for a in parsed.get("animations", []) for e in a.values()]
    assert any("time / 88.333200" in e or "time / 160.000000" in e for e in expressions)

print(f"Created and validated {out}")
