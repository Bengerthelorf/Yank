---
license: apache-2.0
base_model: Qwen/Qwen2.5-0.5B-Instruct
language:
  - zh
  - en
tags:
  - onnx
  - text-classification
  - mobile
  - lora
---

# Yank offline code selector v1

This experimental Android model classifies a number already present in OCR text.
The five outputs are unrelated, food pickup, parcel pickup, restaurant queue and voucher.
Yank first handles explicit labels locally. For a user-selected image it can then suggest additional
spans for review. Suggestions are unchecked until the user selects them.

## Model format

The package targets the Kotlin reader and ONNX Runtime CPU in Yank. The three files under
the yank directory must stay together. The graph consumes token embeddings, rotary position
values and a causal attention mask. It contains the fixed system prompt cache and the
LoRA weights. The separate tables contain byte BPE merges and 4-bit input embeddings.
The output is a five-element softmax. A generic chat interface cannot load this export.

The starting point was the 4-bit MLX conversion of Qwen2.5-0.5B-Instruct, revision
a5339a4131f135d0fdc6a5c8b5bbed2753bbe0f3. Rank-8 LoRA on the last six query and value
projections updated 135,168 parameters using two epochs over 1,784 synthetic labelled spans.
The adapter was trained on synthetic text. No personal messages, screenshots or user
corrections were used for fine-tuning.

## Limitations

The classifier cannot recover digits missing from OCR. Its scores are uncalibrated.
It can confuse similar codes, prices, order IDs, expired vouchers and personal identifiers.
Use the suggested type and digits only after comparing with the original.
This is a narrow Chinese-first experiment. Synthetic text tests do not establish reliability
on real receipts, private messages, new languages, screen layouts or devices.

The runtime verifies all three downloads against sizes and SHA-256 digests included in
the app. Changing files requires a reviewed model version and corresponding app metadata.
See LICENSE and NOTICE.txt for the base license and modifications.
