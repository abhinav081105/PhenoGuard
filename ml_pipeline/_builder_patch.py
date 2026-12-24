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
