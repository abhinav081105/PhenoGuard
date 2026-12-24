#!/usr/bin/env python3
"""Train/evaluate PhenoGuard risk models and export a compact TFLite MLP.

Runs with numpy + scikit-learn + flatbuffers (no TensorFlow required).
"""
from __future__ import annotations

import json
import math
import os
import time
from pathlib import Path

import numpy as np
from sklearn.ensemble import RandomForestClassifier
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import accuracy_score, confusion_matrix, f1_score, precision_score, recall_score
from sklearn.model_selection import train_test_split
from sklearn.neural_network import MLPClassifier

import flatbuffers
from tflite.Model import Model
from tflite.SubGraph import SubGraph
from tflite.Tensor import Tensor
from tflite.OperatorCode import OperatorCode
from tflite.Operator import Operator
from tflite.Buffer import Buffer
from tflite.BuiltinOperator import BuiltinOperator
from tflite.BuiltinOptions import BuiltinOptions
from tflite.TensorType import TensorType
from tflite.FullyConnectedOptions import FullyConnectedOptions
from tflite.FullyConnectedOptionsWeightsFormat import FullyConnectedOptionsWeightsFormat
from tflite.ActivationFunctionType import ActivationFunctionType

SEED = 42
N_SAMPLES = 5000
FEATURE_NAMES = [
    "total_mins",
    "night_ratio",
    "midnight_mins",
    "heavy_app_ratio",
    "switch_velocity_10m",
    "rapid_bounce_ratio",
    "slouch_score",
    "risky_streak",
]
CLASS_NAMES = ["HEALTHY", "GOOD", "RISKY", "NEEDS_ACTION"]


def set_seed(seed: int = SEED) -> None:
    np.random.seed(seed)


def clamp01(x):
    return np.clip(x, 0.0, 1.0)


def generate_dataset(n: int = N_SAMPLES):
    rng = np.random.default_rng(SEED)
    rows = []
    labels = []
    for _ in range(n):
        # sample a latent risk level then generate features around it
        r = rng.random()
        if r < 0.28:
            y = 0  # HEALTHY
            total = rng.normal(70, 35)
            night = rng.beta(1.2, 12)
            midnight = rng.normal(0, 2)
            heavy = rng.beta(1.5, 8)
            switches = rng.normal(4, 3)
            bounce = rng.beta(1.2, 8)
            slouch = rng.beta(1.5, 8)
            streak = rng.choice([0, 0, 0, 1])
        elif r < 0.55:
            y = 1  # GOOD
            total = rng.normal(165, 35)
            night = rng.beta(2, 8)
            midnight = rng.normal(4, 5)
            heavy = rng.beta(2.5, 6)
            switches = rng.normal(10, 5)
            bounce = rng.beta(2, 6)
            slouch = rng.beta(2.5, 6)
            streak = rng.choice([0, 0, 1, 1])
        elif r < 0.82:
            y = 2  # RISKY
            total = rng.normal(255, 40)
            night = rng.beta(4, 5)
            midnight = rng.normal(12, 10)
            heavy = rng.beta(5, 4)
            switches = rng.normal(20, 6)
            bounce = rng.beta(4, 4)
            slouch = rng.beta(4.5, 4)
            streak = rng.choice([1, 1, 2, 2, 3])
        else:
            y = 3  # NEEDS_ACTION
            total = rng.normal(360, 45)
            night = rng.beta(6, 3)
            midnight = rng.normal(35, 15)
            heavy = rng.beta(7, 2.5)
            switches = rng.normal(32, 8)
            bounce = rng.beta(6, 2.5)
            slouch = rng.beta(6.5, 2.5)
            streak = rng.choice([2, 3, 4, 5, 6])

        # add some realistic ambiguity/noise so models aren't trivial
        total += rng.normal(0, 15)
        switches += rng.normal(0, 2)
        bounce += rng.normal(0, 0.05)
        slouch += rng.normal(0, 0.05)
        night += rng.normal(0, 0.03)
        midnight += rng.normal(0, 2)

        # occasional boundary cases
        if rng.random() < 0.05:
            total = rng.uniform(100, 340)
            y = rule_label(total, night, midnight, heavy, switches, bounce, slouch, streak)

        total = float(np.clip(total, 0, 720))
        night = float(clamp01(night))
        midnight = float(np.clip(midnight, 0, 240))
        heavy = float(clamp01(heavy))
        switches = float(np.clip(switches, 0, 80))
        bounce = float(clamp01(bounce))
        slouch = float(clamp01(slouch))
        streak = int(np.clip(round(streak + rng.normal(0, 0.3)), 0, 14))

        # enforce a few strong anchors to mirror product rules
        if midnight >= 20 and total >= 180:
            y = max(y, 3)
        if streak >= 3 and total >= 180:
            y = max(y, 3)
        if total > 320 and y < 2:
            y = 2
        if total < 90 and night < 0.10 and midnight < 5 and heavy < 0.25 and switches < 8 and slouch < 0.25 and streak == 0:
            y = 0

        rows.append([total, night, midnight, heavy, switches, bounce, slouch, float(streak)])
        labels.append(y)
    X = np.array(rows, dtype=np.float32)
    y = np.array(labels, dtype=np.int64)
    return X, y
def rule_label(total, night_ratio, midnight_mins, heavy_ratio, switches, bounce, slouch, risky_streak):
    """Model A: rule baseline mirroring UsageClassifier thresholds/intent."""
    score = 0
    if total >= 120: score += 1
    if total >= 210: score += 2
    if total > 300: score += 2
    if night_ratio >= 0.20: score += 2  # ~15 min in a short active window / strong late-night signal
    if night_ratio >= 0.35: score += 1
    if midnight_mins >= 15: score += 2
    if heavy_ratio >= 0.35: score += 1
    if heavy_ratio >= 0.55: score += 2
    if switches >= 20: score += 1
    if bounce >= 0.45: score += 1
    if slouch >= 0.60: score += 1

    if midnight_mins >= 15:
        return 3
    if total > 300:
        return 3
    if risky_streak >= 3:
        return 3
    if total >= 210:
        return 2
    if night_ratio >= 0.20 or heavy_ratio >= 0.55 or switches >= 20 or bounce >= 0.50 or slouch >= 0.70 or (1 <= risky_streak <= 2):
        return 2
    if total >= 120 or night_ratio > 0.05 or heavy_ratio >= 0.25 or switches >= 10:
        return 1
    return 0


def rule_predict(X: np.ndarray) -> np.ndarray:
    preds = []
    for row in X:
        preds.append(rule_label(*row.tolist()))
    return np.array(preds, dtype=np.int64)


def compute_scaler(X_train: np.ndarray) -> Dict[str, List[float]]:
    mean = X_train.mean(axis=0)
    std = X_train.std(axis=0)
    std = np.where(std < 1e-6, 1.0, std)
    return {
        "feature_names": FEATURE_NAMES,
        "mean": [float(x) for x in mean],
        "std": [float(x) for x in std],
    }


def normalize(X: np.ndarray, scaler: Dict[str, List[float]]) -> np.ndarray:
    mean = np.array(scaler["mean"], dtype=np.float32)
    std = np.array(scaler["std"], dtype=np.float32)
    return ((X - mean) / std).astype(np.float32)


def evaluate(name: str, y_true, y_pred, model_size_kb: float, latency_ms: float) -> Dict:
    return {
        "model": name,
        "accuracy": float(accuracy_score(y_true, y_pred)),
        "macro_precision": float(precision_score(y_true, y_pred, average="macro", zero_division=0)),
        "macro_recall": float(recall_score(y_true, y_pred, average="macro", zero_division=0)),
        "macro_f1": float(f1_score(y_true, y_pred, average="macro", zero_division=0)),
        "model_size_kb": float(model_size_kb),
        "inference_latency_ms": float(latency_ms),
        "confusion_matrix": confusion_matrix(y_true, y_pred, labels=[0,1,2,3]).tolist(),
    }
def softmax(logits: np.ndarray) -> np.ndarray:
    z = logits - np.max(logits, axis=-1, keepdims=True)
    e = np.exp(z)
    return e / np.sum(e, axis=-1, keepdims=True)


def relu(x: np.ndarray) -> np.ndarray:
    return np.maximum(0.0, x)


def mlp_forward(X: np.ndarray, params: Dict[str, np.ndarray]) -> np.ndarray:
    # Dense(8->32) + ReLU + Dense(32->16) + ReLU + Dense(16->4) + Softmax
    z1 = X @ params["W1"] + params["b1"]
    a1 = relu(z1)
    z2 = a1 @ params["W2"] + params["b2"]
    a2 = relu(z2)
    z3 = a2 @ params["W3"] + params["b3"]
    return softmax(z3)


def predict_mlp(X: np.ndarray, params: Dict[str, np.ndarray]) -> np.ndarray:
    probs = mlp_forward(X, params)
    return np.argmax(probs, axis=1).astype(np.int64)


def measure_latency_ms(fn, X: np.ndarray, runs: int = 200) -> float:
    # average single-sample latency
    sample = X[:1]
    for _ in range(20):
        fn(sample)
    t0 = time.perf_counter()
    for _ in range(runs):
        fn(sample)
    t1 = time.perf_counter()
    return ((t1 - t0) / runs) * 1000.0
# ---------------- TFLite flatbuffer builder (manual, schema-package compatible) ----------------

def _pad_to(b: bytes, align: int = 4) -> bytes:
    pad = (-len(b)) % align
    return b + (b"\x00" * pad)


def build_mlp_tflite(params: dict) -> bytes:
    """Build a TFLite model: input(1,8) -> FC(32)+RELU -> FC(16)+RELU -> FC(4) -> SOFTMAX.
    Uses raw flatbuffers.Builder (no generated Start/End helpers needed).
    """
    # TFLite FULLY_CONNECTED weights shape [out, in]
    W1 = np.asarray(params["W1"]).T.astype(np.float32)  # (32,8)
    b1 = np.asarray(params["b1"]).astype(np.float32)     # (32,)
    W2 = np.asarray(params["W2"]).T.astype(np.float32)  # (16,32)
    b2 = np.asarray(params["b2"]).astype(np.float32)     # (16,)
    W3 = np.asarray(params["W3"]).T.astype(np.float32)  # (4,16)
    b3 = np.asarray(params["b3"]).astype(np.float32)     # (4,)

    b = flatbuffers.Builder(16 * 1024)

    def vec_bytes(data: bytes):
        data = _pad_to(bytes(data), 4)
        return b.CreateByteVector(data)

    def str_off(s: str):
        return b.CreateString(s)

    def int_vec(values):
        b.StartVector(4, len(values), 4)
        for v in reversed(values):
            b.PrependInt32(int(v))
        return b.EndVector()

    def float_vec(arr: np.ndarray):
        # store as byte vector (raw bytes) inside Buffer.data; tensors reference buffer index
        return vec_bytes(arr.astype(np.float32).tobytes(order="C"))

    # ---- Buffers (table: Data=slot0, Offset=slot1, Size=slot2) ----
    # buffer 0 empty, others contain weight bytes
    buf_data_offs = [None]
    for arr in [W1, b1, W2, b2, W3, b3]:
        buf_data_offs.append(vec_bytes(arr.astype(np.float32).tobytes(order="C")))

    buffer_offs = []
    # empty buffer 0
    b.StartObject(3)
    # no data
    buffer_offs.append(b.EndObject())
    # weight buffers
    for data_off in buf_data_offs[1:]:
        b.StartObject(3)
        b.PrependUOffsetTRelativeSlot(0, data_off, 0)  # Data
        buffer_offs.append(b.EndObject())

    # Model.Buffers vector (slot 4)
    b.StartVector(4, len(buffer_offs), 4)
    for off in reversed(buffer_offs):
        b.PrependUOffsetTRelative(off)
    buffers_vec = b.EndVector()

    # ---- Tensors ----
    # helper to create Tensor table
    # Tensor slots: Shape=0, Type=1, Buffer=2, Name=3, Quantization=4, IsVariable=5, Sparsity=6, ShapeSignature=7, HasRank=8, VariantTensors=9
    tensor_defs = [
        ("input",   [1, 8],  TensorType.FLOAT32, 0),
        ("fc1_w",   [32, 8], TensorType.FLOAT32, 1),
        ("fc1_b",   [32],    TensorType.FLOAT32, 2),
        ("fc1_out", [1, 32], TensorType.FLOAT32, 0),
        ("fc2_w",   [16,32], TensorType.FLOAT32, 3),
        ("fc2_b",   [16],    TensorType.FLOAT32, 4),
        ("fc2_out", [1, 16], TensorType.FLOAT32, 0),
        ("fc3_w",   [4, 16], TensorType.FLOAT32, 5),
        ("fc3_b",   [4],     TensorType.FLOAT32, 6),
        ("fc3_out", [1, 4],  TensorType.FLOAT32, 0),
        ("output",  [1, 4],  TensorType.FLOAT32, 0),
    ]
    # precreate strings and shapes (must be created before StartObject)
    tensor_name_offs = [str_off(n) for n,_,__,___ in tensor_defs]
    tensor_shape_offs = [int_vec(shape) for _,shape,__,___ in tensor_defs]

    tensor_offs = []
    for i,(name,shape,dtype,buf_idx) in enumerate(tensor_defs):
        b.StartObject(10)
        b.PrependUOffsetTRelativeSlot(0, tensor_shape_offs[i], 0)  # Shape
        b.PrependInt8Slot(1, int(dtype), 0)                          # Type
        b.PrependUint32Slot(2, int(buf_idx), 0)                      # Buffer
        b.PrependUOffsetTRelativeSlot(3, tensor_name_offs[i], 0)     # Name
        tensor_offs.append(b.EndObject())

    b.StartVector(4, len(tensor_offs), 4)
    for off in reversed(tensor_offs):
        b.PrependUOffsetTRelative(off)
    tensors_vec = b.EndVector()

    # ---- OperatorCodes ----
    # OperatorCode slots: DeprecatedBuiltinCode=0(int8), CustomCode=1, Version=2(int32), BuiltinCode=3(int32)
    def make_opcode(builtin_code: int, version: int = 1):
        b.StartObject(4)
        b.PrependInt8Slot(0, int(builtin_code) if builtin_code < 128 else 32, 0)  # deprecated fallback
        b.PrependInt32Slot(2, int(version), 1)
        b.PrependInt32Slot(3, int(builtin_code), 0)
        return b.EndObject()

    opcode_offs = [
        make_opcode(BuiltinOperator.FULLY_CONNECTED, 1),
        make_opcode(BuiltinOperator.RELU, 1),
        make_opcode(BuiltinOperator.SOFTMAX, 1),
    ]
    b.StartVector(4, len(opcode_offs), 4)
    for off in reversed(opcode_offs):
        b.PrependUOffsetTRelative(off)
    opcodes_vec = b.EndVector()

    # ---- FullyConnectedOptions ----
    # slots: FusedActivationFunction=0, WeightsFormat=1, KeepNumDims=2, AsymmetricQuantizeInputs=3, QuantizedBiasType=4
    def make_fc_options():
        b.StartObject(5)
        b.PrependInt8Slot(0, int(ActivationFunctionType.NONE), 0)
        b.PrependInt8Slot(1, int(FullyConnectedOptionsWeightsFormat.DEFAULT), 0)
        b.PrependBoolSlot(2, False, False)
        b.PrependBoolSlot(3, False, False)
        # QuantizedBiasType default 0
        return b.EndObject()

    fc_opts1 = make_fc_options()
    fc_opts2 = make_fc_options()
    fc_opts3 = make_fc_options()

    # ---- Operators ----
    # Operator slots: OpcodeIndex=0, Inputs=1, Outputs=2, BuiltinOptionsType=3, BuiltinOptions=4, CustomOptions=5, CustomOptionsFormat=6, MutatingVariableInputs=7, Intermediates=8
    def make_operator(opcode_index, inputs, outputs, opts_type=0, opts_off=0):
        inputs_off = int_vec(inputs)
        outputs_off = int_vec(outputs)
        b.StartObject(9)
        b.PrependUint32Slot(0, int(opcode_index), 0)
        b.PrependUOffsetTRelativeSlot(1, inputs_off, 0)
        b.PrependUOffsetTRelativeSlot(2, outputs_off, 0)
        if opts_type != 0 and opts_off != 0:
            b.PrependUint8Slot(3, int(opts_type), 0)
            b.PrependUOffsetTRelativeSlot(4, opts_off, 0)
        return b.EndObject()

    FC_OPT_TYPE = int(BuiltinOptions.FullyConnectedOptions)  # should be 8
    ops = [
        make_operator(0, [0,1,2], [3], FC_OPT_TYPE, fc_opts1),  # fc1
        make_operator(1, [3], [3]),                                # relu
        make_operator(0, [3,4,5], [6], FC_OPT_TYPE, fc_opts2),  # fc2
        make_operator(1, [6], [6]),                                # relu
        make_operator(0, [6,7,8], [9], FC_OPT_TYPE, fc_opts3),  # fc3
        make_operator(2, [9], [10]),                               # softmax
    ]
    b.StartVector(4, len(ops), 4)
    for off in reversed(ops):
        b.PrependUOffsetTRelative(off)
    ops_vec = b.EndVector()

    # ---- SubGraph ----
    # SubGraph slots: Tensors=0, Inputs=1, Outputs=2, Operators=3, Name=4
    sg_inputs = int_vec([0])
    sg_outputs = int_vec([10])
    b.StartObject(5)
    b.PrependUOffsetTRelativeSlot(0, tensors_vec, 0)
    b.PrependUOffsetTRelativeSlot(1, sg_inputs, 0)
    b.PrependUOffsetTRelativeSlot(2, sg_outputs, 0)
    b.PrependUOffsetTRelativeSlot(3, ops_vec, 0)
    subgraph_off = b.EndObject()

    b.StartVector(4, 1, 4)
    b.PrependUOffsetTRelative(subgraph_off)
    subgraphs_vec = b.EndVector()

    desc_off = str_off("PhenoGuard MLP risk model (8->32->16->4)")

    # ---- Model ----
    # Model slots: Version=0, OperatorCodes=1, Subgraphs=2, Description=3, Buffers=4, MetadataBuffer=5, Metadata=6, SignatureDefs=7
    b.StartObject(8)
    b.PrependUint32Slot(0, 3, 0)                           # Version
    b.PrependUOffsetTRelativeSlot(1, opcodes_vec, 0)       # OperatorCodes
    b.PrependUOffsetTRelativeSlot(2, subgraphs_vec, 0)     # Subgraphs
    b.PrependUOffsetTRelativeSlot(3, desc_off, 0)          # Description
    b.PrependUOffsetTRelativeSlot(4, buffers_vec, 0)       # Buffers
    model_off = b.EndObject()

    b.Finish(model_off, file_identifier=b"TFL3")
    return bytes(b.Output())


# append main training/export logic
def make_report_table(results):
    headers = ["Model","Accuracy","Macro Precision","Macro Recall","Macro F1","Model Size (KB)","Inference Latency (ms)"]
    lines = ["| " + " | ".join(headers) + " |", "|" + "|".join(["---"]*len(headers)) + "|"]
    for r in results:
        lines.append("| {} | {:.4f} | {:.4f} | {:.4f} | {:.4f} | {:.2f} | {:.4f} |".format(
            r["model"], r["accuracy"], r["macro_precision"], r["macro_recall"], r["macro_f1"], r["model_size_kb"], r["inference_latency_ms"]))
    return "\n".join(lines)


def main():
    set_seed(SEED)
    root = Path(__file__).resolve().parents[1]
    assets = root / "app" / "src" / "main" / "assets"
    assets.mkdir(parents=True, exist_ok=True)
    out_json = Path(__file__).resolve().parent / "eval_results.json"

    X, y = generate_dataset(N_SAMPLES)
    X_train, X_test, y_train, y_test = train_test_split(X, y, test_size=0.2, stratify=y, random_state=SEED)

    scaler = compute_scaler(X_train)
    Xtr = normalize(X_train, scaler)
    Xte = normalize(X_test, scaler)

    results = []

    # Model A: rule-based baseline
    y_pred_a = rule_predict(X_test)
    results.append(evaluate("A) Rule-Based Heuristic", y_test, y_pred_a, model_size_kb=0.0, latency_ms=measure_latency_ms(lambda s: rule_predict(s), X_test)))

    # Model B: Logistic Regression
    lr = LogisticRegression(max_iter=1000, solver="lbfgs", random_state=SEED)
    lr.fit(Xtr, y_train)
    y_pred_b = lr.predict(Xte)
    results.append(evaluate("B) Logistic Regression", y_test, y_pred_b, model_size_kb=(lr.coef_.nbytes + lr.intercept_.nbytes)/1024, latency_ms=measure_latency_ms(lambda s: lr.predict(s), Xte)))

    # Model C: Random Forest
    rf = RandomForestClassifier(n_estimators=200, max_depth=10, min_samples_leaf=2, random_state=SEED, n_jobs=1)
    rf.fit(Xtr, y_train)
    y_pred_c = rf.predict(Xte)
    # rough size: sum of tree node arrays
    rf_bytes = sum(t.tree_.node_count * 64 for t in rf.estimators_)
    results.append(evaluate("C) Random Forest", y_test, y_pred_c, model_size_kb=rf_bytes/1024, latency_ms=measure_latency_ms(lambda s: rf.predict(s), Xte)))

    # Model D: compact 2-layer MLP (8->32->16->4)
    mlp = MLPClassifier(hidden_layer_sizes=(32,16), activation='relu', solver='adam', alpha=1e-4,
                        batch_size=32, learning_rate_init=0.01, max_iter=60, random_state=SEED,
                        early_stopping=True, n_iter_no_change=8, verbose=False)
    mlp.fit(Xtr, y_train)
    y_pred_d = mlp.predict(Xte)

    params = {
        "W1": mlp.coefs_[0].astype(np.float32), "b1": mlp.intercepts_[0].astype(np.float32),
        "W2": mlp.coefs_[1].astype(np.float32), "b2": mlp.intercepts_[1].astype(np.float32),
        "W3": mlp.coefs_[2].astype(np.float32), "b3": mlp.intercepts_[2].astype(np.float32),
    }

    # export TFLite
    tflite_bytes = build_mlp_tflite(params)
    tflite_path = assets / "risk_model.tflite"
    tflite_path.write_bytes(tflite_bytes)

    # save scaler
    scaler_path = assets / "feature_scaler.json"
    scaler["class_names"] = CLASS_NAMES
    scaler["schema"] = 1
    scaler_path.write_text(json.dumps(scaler, indent=2), encoding="utf-8")

    model_size_kb = len(tflite_bytes) / 1024.0
    latency_ms = measure_latency_ms(lambda s: predict_mlp(s, params), Xte)
    # also measure exported-model-ish latency note (python-side proxy)
    results.append(evaluate("D) Compact MLP (TFLite export)", y_test, y_pred_d, model_size_kb=model_size_kb, latency_ms=latency_ms))

    report = {
        "seed": SEED,
        "samples": N_SAMPLES,
        "split": {"train": int(len(y_train)), "test": int(len(y_test))},
        "feature_names": FEATURE_NAMES,
        "class_names": CLASS_NAMES,
        "results": results,
    }
    out_json.write_text(json.dumps(report, indent=2), encoding="utf-8")

    table = make_report_table(results)
    print("\n# PhenoGuard Model Evaluation\n")
    print(table)
    print("\nConfusion matrices (rows=true, cols=pred, classes=[HEALTHY,GOOD,RISKY,NEEDS_ACTION]):")
    for r in results:
        print(f"\n## {r['model']}")
        print("```")
        for row in r["confusion_matrix"]:
            print(row)
        print("```")
    print(f"\nSaved: {tflite_path}")
    print(f"Saved: {scaler_path}")
    print(f"Saved: {out_json}")


if __name__ == "__main__":
    main()


