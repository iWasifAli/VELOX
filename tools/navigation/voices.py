"""Render VELOX's short, fixed English prompts with an offline statistical voice.

The original script and rendered Ogg files use the project's Apache-2.0 license.
Only synthesized phrases are bundled. No recording, speech engine or model is
copied into the app. The build-host voice is CMU Flite 2.2's US SLT statistical
voice. See https://github.com/festvox/flite/blob/master/COPYING for the software
license. Tested with Debian libflite1 2.2-7 and FFmpeg 7.1 with flite and libvorbis.
Regenerate from the repository with python3 tools/navigation/voices.py.
"""
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import re
import subprocess


def prompts(source):
    block = re.search(r"enum class Prompt\b[^{}]*\{([^{}]*)\}", source)
    if not block:
        raise ValueError("Missing or unsupported Prompt enum")
    body = block[1].strip().rstrip(",").strip()
    entry = re.compile(r'([A-Za-z][A-Za-z0-9_]*)\(("(?:[^"\\]|\\.)*")\)')
    result = {}
    while body:
        match = entry.match(body)
        if not match or match[1].lower() in result:
            raise ValueError("Invalid or duplicate Prompt entry")
        phrase = json.loads(match[2])
        if not phrase.isprintable() or "$" in phrase or (match[1] != "Quiet" and not phrase.strip()):
            raise ValueError("Expected a literal voice prompt")
        result[match[1].lower()] = phrase
        body = body[match.end():].lstrip()
        if body and not body.startswith(","):
            raise ValueError("Unsupported Prompt declaration")
        body = body[1:].lstrip()
    if result.pop("quiet", None) != "" or not result:
        raise ValueError("Expected Quiet and at least one spoken prompt")
    return result


def render(source, output):
    phrases = prompts(source.read_text(encoding="utf-8"))
    output.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=output) as staging:
        stage = Path(staging)
        for name, phrase in phrases.items():
            # Keep every character out of FFmpeg's filter language.
            (stage / "prompt.txt").write_text(phrase, encoding="utf-8")
            subprocess.run([
                "ffmpeg", "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i",
                "flite=textfile=prompt.txt:voice=slt", "-c:a", "libvorbis", "-ar", "16000",
                "-ac", "1", "-q:a", "3", "-map_metadata", "-1", "-flags:a", "+bitexact",
                "-fflags", "+bitexact", "-y", f"guide_{name}.ogg",
            ], cwd=stage, check=True)
        for name in phrases:
            target = output / f"guide_{name}.ogg"
            (stage / target.name).replace(target)
            print(target.name, target.stat().st_size)


if __name__ == "__main__":
    main = Path(__file__).resolve().parents[2] / "android/app/src/main"
    render(main / "java/work/velox/launcher/navigation/Guidance.kt", main / "res/raw")
