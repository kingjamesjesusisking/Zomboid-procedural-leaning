"""Generate KINETIC Idles ext-state nodes (self-contained: no x_extends into vanilla files).

Usage: python gen_ext_nodes.py <vanilla AnimSets/player/ext dir> <output mod root>
Each idle gets: base (unarmed/1-hand), 2H (2handed OR spear) and Rifle (firearm) variants,
mirroring the vanilla emote layout. Placeholder clips are vanilla Bob_* clips until KINETIC
clips exist; swap a clip by editing IDLES below and re-running.
"""
import re, sys
from pathlib import Path

EXT_X = "9db6e438-3b47-4a74-9e5c-2d41f02867e0"      # vanilla Ext condition key (Ext01.xml)
EXT_OR_X = "e8324a86-6524-4916-a24a-0bac76b9e5cc"   # second Ext key inside the 2H "OR spear" branch
FINISH_X = "a59fe5d8-b38d-4496-85ee-1e304dab7db9"   # ExtFinishing event key (Ext01.xml)
# v0.2.0 reaction node: id, clip (looped hold pose)
KNEES = ("KIN_HandsOnKnees", "Bob_EmoteBentDouble")
# v0.2.0 vanilla pain fidgets used as-is (QC only): clip names
PAIN_CLIPS = ["Bob_EmotePainLeftArm", "Bob_EmotePainRightArm", "Bob_EmotePainLeftHand", "Bob_EmotePainRightHand",
              "Bob_EmotePainLeftLeg", "Bob_EmotePainRightLeg", "Bob_EmotePainHead", "Bob_EmotePainHead02",
              "Bob_EmotePainStomach", "Bob_EmotePainStomach02", "Bob_EmotePainTorso"]

# id, base clip, 2H clip, rifle clip
IDLES = [
    ("KIN_ScratchHead", "Bob_EmoteWipeHead",       "Bob_EmoteWipeHead2H",       "Bob_EmoteWipeHead2H"),
    ("KIN_ShiftWeight", "Bob_EmoteShiftWeight",    "Bob_EmoteShiftWeight2H",    "Bob_EmoteShiftWeight2H"),
    ("KIN_Stretch",     "Bob_EmoteTiredStretch",   "Bob_EmoteTiredStretch2H",   "Bob_EmoteTiredStretch2H"),
    ("KIN_Collar",      "Bob_EmotePullAtCollar",   "Bob_EmotePullAtCollar2H",   "Bob_EmotePullAtCollar2H"),
    ("KIN_RubEyes",     "Bob_EmoteHoldBridgeNose", "Bob_EmoteHoldBridgeNose2H", "Bob_EmoteHoldBridgeNose2H"),
    ("KIN_WipeBrow",    "Bob_EmoteWipeBrow",       "Bob_EmoteWipeBrow2H",       "Bob_EmoteWipeBrow2H"),
    # v0.1.1 QC fix: the 2H/Rifle variants were the UNARMED clip (arms popped off the weapon pose)
    ("KIN_LookAround1", "Bob_IdleExt01",           "Bob_IdleBatExt01",          "Bob_IdleRifleExt01"),
    ("KIN_LookAround2", "Bob_IdleExt02",           "Bob_IdleBatExt02",          "Bob_IdleRifleExt02"),
    # v0.1.1: both are vanilla's own idle fidgets (Ext05 / Ext03), clean loops, own weapon variants
    ("KIN_ChewNails",   "Bob_EmoteChewNails",      "Bob_EmoteChewNails2H",      "Bob_EmoteChewNails2H"),
    ("KIN_LookAround3", "Bob_IdleExt03",           "Bob_IdleBatExt03",          "Bob_IdleRifleExt03"),
    # v0.3.0 mocap (converted by tools/mocap_to_pz.py, clip in media/anims_X/Bob). The armed
    # variants use vanilla look-around clips: the mocap is unarmed.
    ("KIN_Mocap01",     "Bob_KIN_Mocap01",         "Bob_IdleBatExt01",          "Bob_IdleRifleExt01"),
]
# Clips shipped by this mod (QC reads them from the mod, warn-only while they are test takes).
MOD_CLIPS = {"Bob_KIN_Mocap01"}

def main(vanilla_ext: Path, out_root: Path):
    out = out_root / "42/media/AnimSets/player/ext"
    out.mkdir(parents=True, exist_ok=True)
    base = (vanilla_ext / "Ext01.xml").read_text(encoding="utf-8")
    assert EXT_X in base and "<m_Name>Ext01</m_Name>" in base, "Ext01.xml layout changed"
    assert f'<m_Events x_name="{FINISH_X}">' in base and "<m_EventName>ExtFinishing</m_EventName>" in base, "ExtFinishing key changed"
    base = base.replace("<m_Name>Ext01</m_Name>", "<m_Name>Kinetic_IdleBase</m_Name>", 1)
    base = re.sub(r"(<m_Conditions x_name=\"%s\">.*?<m_Value>)[^<]*(</m_Value>)" % EXT_X,
                  r"\g<1>KIN__never\g<2>", base, count=1, flags=re.S)
    assert "KIN__never" in base
    (out / "Kinetic_IdleBase.xml").write_text(base, encoding="utf-8")
    two_h = (vanilla_ext / "WipeHead2H.xml").read_text(encoding="utf-8")
    rifle = (vanilla_ext / "WipeHeadRifle.xml").read_text(encoding="utf-8")
    assert EXT_OR_X in two_h
    for idle, c0, c2, cr in IDLES:
        (out / f"{idle}.xml").write_text(f'''<?xml version="1.0" encoding="utf-8"?>
<animNode x_extends="Kinetic_IdleBase.xml">
\t<m_Name>{idle}</m_Name>
\t<m_AnimName>{c0}</m_AnimName>
\t<m_Conditions x_name="{EXT_X}">
\t\t<m_Value>{idle}</m_Value>
\t</m_Conditions>
</animNode>
''', encoding="utf-8")
        t = two_h.replace('x_extends="WipeHead.xml"', f'x_extends="{idle}.xml"')
        t = t.replace("<m_Name>WipeHead2H</m_Name>", f"<m_Name>{idle}2H</m_Name>")
        t = t.replace("<m_AnimName>Bob_EmoteWipeHead2H</m_AnimName>", f"<m_AnimName>{c2}</m_AnimName>")
        t = t.replace("<m_Value>WipeHead</m_Value>", f"<m_Value>{idle}</m_Value>")
        assert not re.search(r'x_extends="WipeHead|<m_Name>WipeHead|<m_Value>WipeHead<', t), idle
        (out / f"{idle}2H.xml").write_text(t, encoding="utf-8")
        r = rifle.replace('x_extends="WipeHead.xml"', f'x_extends="{idle}.xml"')
        r = r.replace("<m_Name>WipeHeadRifle</m_Name>", f"<m_Name>{idle}Rifle</m_Name>")
        r = r.replace("<m_AnimName>Bob_EmoteWipeHead2H</m_AnimName>", f"<m_AnimName>{cr}</m_AnimName>")
        assert not re.search(r'x_extends="WipeHead|<m_Name>WipeHead|<m_Value>WipeHead<', r), idle
        (out / f"{idle}Rifle.xml").write_text(r, encoding="utf-8")
    # v0.2.0: hands on the knees after running (vanilla clip, our looped node). The base's
    # ExtFinishing event (same x_name) is blanked, the vanilla way to drop an inherited event (337
    # nodes do it, e.g. buck/followwall/run.xml), so the loop does not end itself after one
    # cycle; Main reports ExtFinishing when the hold time is over. Unarmed / one-handed only
    # (Main never plays it with a two-handed item), so there are no 2H/Rifle variants.
    (out / f"{KNEES[0]}.xml").write_text(f'''<?xml version="1.0" encoding="utf-8"?>
<animNode x_extends="Kinetic_IdleBase.xml">
	<m_Name>{KNEES[0]}</m_Name>
	<m_AnimName>{KNEES[1]}</m_AnimName>
	<m_Looped>true</m_Looped>
	<m_BlendTime>0.50</m_BlendTime>
	<m_BlendOutTime>0.60</m_BlendOutTime>
	<m_Conditions x_name="{EXT_X}">
		<m_Value>{KNEES[0]}</m_Value>
	</m_Conditions>
	<m_Events x_name="{FINISH_X}">
		<m_EventName></m_EventName>
		<m_Time>Start</m_Time>
		<m_ParameterValue></m_ParameterValue>
	</m_Events>
</animNode>
''', encoding="utf-8")
    print(f"wrote {2 + 3 * len(IDLES)} nodes to {out}")

if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
