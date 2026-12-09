"""서버에 올린 리소스 파일들의 크기와 SHA-256을 계산해 앱이 읽는 리소스 목록(resources.json)을 만든다.

업데이트 절차: 새 파일을 서버에 올린다 -> 이 스크립트로 resources.json을 만든다 -> Config 폴더에 올린다.
앱은 시작할 때 이 목록을 읽어, 설치된 파일의 SHA-256이 목록과 다르면 새로 받는다.

사용법:
  python make_manifest.py --models <Models 폴더의 로컬 사본> --rules <fashion_rules.json> --profanity <profanity.json> --wakeword <ko_wakeword.onnx> --toxic <toxic 폴더> --out resources.json [--version 2026-10-30]
    [--imagecheck <image_check.json>] [--known 파일이름=크기:sha256 ...]

  --base <현재 서버의 resources.json>: 이 목록을 바탕으로, 이번에 준 묶음만 바꾸고 나머지는 그대로 둔다.
    사전이나 규칙 표만 고칠 때 쓴다. --base 없이 일부만 주면 그 묶음만 들어 있는 목록이 만들어져 나머지 묶음의 업데이트가 멈춘다.
  --rules, --profanity 파일은 Config 폴더에 올리는 작은 파일이다. profanity.json은 앱과 커뮤니티 서버가 같은 사전을 쓰도록,
  server/profanity.json(서버) 한 파일을 그대로 올린다. 사전을 고쳤으면 파일을 올린 뒤 이 스크립트로 목록을 다시 만들어 올려야 앱이 받는다.

  --toxic <폴더>: 유해 표현 AI 모델 묶음. 폴더에 kcelectra_small_toxic_int8.onnx, kcelectra_small_toxic_config.json, kcelectra_small_toxic_vocab.txt가 모두 있어야 한다
  (export_vstyle_android.ipynb가 만든 android.zip의 파일들). 파일 세 개는 Models 폴더에 올린다.

  --models 폴더에서 아래 파일을 찾는다. 없는 묶음은 목록에서 빠지고, 앱은 그 묶음을 업데이트하지 않는다.
    clip     : mobileclip_s2_image.onnx, clip_tag_embeddings.json, clip_item_embeddings.json (한 묶음)
    detector : dfine_n_fashion_v3.onnx
    gemma    : gemma-*.litertlm 하나 (여러 개이면 --gemma-file로 지정)
  --known: 로컬에 파일이 없을 때(예: 2GB가 넘는 모델) 미리 계산한 크기와 SHA-256을 직접 준다.

format 값은 앱(ResourceManifest.kt의 SUPPORTED_FORMATS)이 이해하는 값과 같아야 한다.
모델의 입력/출력 구조를 바꿀 때는 앱 코드를 고치고 두 곳의 format을 함께 올린다.
"""
import argparse
import datetime
import hashlib
import json
import re
import sys
from pathlib import Path

SCHEMA_VERSION = 1

# ResourceManifest.kt의 SUPPORTED_FORMATS와 같은 값
FORMATS = {
    "clip": "mobileclip-s2-fp16w-v1",
    "gemma": "litertlm-gemma4-vision-v1",
    "rules": "fashion-rules-v1",
    "detector": "dfine-n-fashion-416-v2",
    "wakeword": "oww-ko-v1",
    "tts": "supertonic-3-onnx-v1",
    "stt": "sensevoice-silero-onnx-v1",
    "profanity": "profanity-v1",
    "toxic": "toxic-v1",
    "imagecheck": "image-check-v1",
}
CLIP_FILES = ["mobileclip_s2_image.onnx", "clip_tag_embeddings.json", "clip_item_embeddings.json"]
DETECTOR_FILE = "dfine_n_fashion_v3.onnx"
TOXIC_FILES = ["kcelectra_small_toxic_int8.onnx", "kcelectra_small_toxic_config.json", "kcelectra_small_toxic_vocab.txt"]
TTS_FILES = [
    "tts.json",
    "unicode_indexer.json",
    "F1.json",
    "duration_predictor.onnx",
    "text_encoder.onnx",
    "vector_estimator.onnx",
    "vocoder.onnx",
]
STT_FILES = ["silero_vad.onnx", "model.int8.onnx", "tokens.txt"]


def sha256_of(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def describe(path: Path, known: dict) -> dict:
    if path.name in known:
        size, sha = known[path.name]
        return {"name": path.name, "size": size, "sha256": sha}
    if not path.is_file():
        raise FileNotFoundError(path)
    print(f"  {path.name} 해시 계산 중...", file=sys.stderr)
    return {"name": path.name, "size": path.stat().st_size, "sha256": sha256_of(path)}


def parse_known(items):
    known = {}
    for item in items or []:
        name, _, rest = item.partition("=")
        size, _, sha = rest.partition(":")
        if not (name and size.isdigit() and len(sha) == 64):
            sys.exit(f"--known 형식이 올바르지 않아요: {item} (파일이름=크기:sha256)")
        known[name] = (int(size), sha.lower())
    return known


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--models", type=Path, help="Models 폴더의 로컬 사본")
    parser.add_argument("--rules", type=Path, help="fashion_rules.json")
    parser.add_argument("--wakeword", type=Path, help="ko_wakeword.onnx (호출어 모델)")
    parser.add_argument("--profanity", type=Path, help="profanity.json (비속어 사전)")
    parser.add_argument("--toxic", type=Path, help="kcelectra_small_toxic_int8.onnx, kcelectra_small_toxic_config.json, kcelectra_small_toxic_vocab.txt가 들어 있는 폴더 (유해 표현 AI 모델)")
    parser.add_argument("--tts", type=Path, help="Supertonic-3 ONNX TTS 모델 파일 7개가 들어 있는 폴더")
    parser.add_argument("--stt", type=Path, help="Silero VAD + SenseVoice ONNX 파일(silero_vad.onnx, model.int8.onnx, tokens.txt)이 들어 있는 폴더")
    parser.add_argument("--imagecheck", type=Path, help="image_check.json (커뮤니티 사진 검사 분류 문구와 임계값. tools/clip/generate_image_check.py가 만든다)")
    parser.add_argument("--base", type=Path, help="현재 서버의 resources.json (이번에 주지 않은 묶음을 그대로 가져온다)")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--version", default=datetime.date.today().isoformat())
    parser.add_argument("--gemma-file", help="gemma 파일 이름 (--models 폴더에 여러 개일 때)")
    parser.add_argument("--known", nargs="*", help="파일이름=크기:sha256")
    args = parser.parse_args()
    known = parse_known(args.known)

    resources = {}
    if args.base:
        base = json.loads(args.base.read_text(encoding="utf-8"))
        if base.get("schemaVersion") != SCHEMA_VERSION:
            sys.exit(f"--base의 schemaVersion이 {SCHEMA_VERSION}이 아니에요: {base.get('schemaVersion')}")
        resources.update(base.get("resources", {}))

    def add(group, paths):
        resources[group] = {
            "version": args.version,
            "format": FORMATS[group],
            "files": [describe(p, known) for p in paths],
        }

    if args.models:
        models = args.models
        if all((models / n).exists() or n in known for n in CLIP_FILES):
            add("clip", [models / n for n in CLIP_FILES])
        if (models / DETECTOR_FILE).exists() or DETECTOR_FILE in known:
            add("detector", [models / DETECTOR_FILE])
        gemma = [args.gemma_file] if args.gemma_file else sorted(p.name for p in models.glob("gemma-*.litertlm"))
        if not gemma:
            gemma = sorted(n for n in known if n.startswith("gemma-") and n.endswith(".litertlm"))
        if len(gemma) == 1:
            add("gemma", [models / gemma[0]])
        elif len(gemma) > 1:
            sys.exit(f"gemma 파일이 여러 개예요 {gemma}. --gemma-file로 하나를 지정하세요.")
    if args.rules:
        add("rules", [args.rules])
    if args.profanity:
        add("profanity", [args.profanity])
    if args.imagecheck:
        add("imagecheck", [args.imagecheck])
    if args.wakeword:
        add("wakeword", [args.wakeword])
    if args.toxic:
        missing = [n for n in TOXIC_FILES if not (args.toxic / n).is_file() and n not in known]
        if missing:
            sys.exit(f"--toxic 폴더에 {missing} 파일이 없어요.")
        add("toxic", [args.toxic / n for n in TOXIC_FILES])
    if args.tts:
        missing = [n for n in TTS_FILES if not (args.tts / n).is_file() and n not in known]
        if missing:
            sys.exit(f"--tts 폴더에 {missing} 파일이 없어요.")
        add("tts", [args.tts / n for n in TTS_FILES])
    if args.stt:
        missing = [n for n in STT_FILES if not (args.stt / n).is_file() and n not in known]
        if missing:
            sys.exit(f"--stt 폴더에 {missing} 파일이 없어요.")
        add("stt", [args.stt / n for n in STT_FILES])
    if not resources:
        sys.exit("올릴 리소스를 찾지 못했어요. --models, --rules, --profanity, --wakeword를 확인하세요.")

    manifest = {"schemaVersion": SCHEMA_VERSION, "resources": resources}
    args.out.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"저장: {args.out} (묶음: {', '.join(resources)})", file=sys.stderr)


if __name__ == "__main__":
    main()
