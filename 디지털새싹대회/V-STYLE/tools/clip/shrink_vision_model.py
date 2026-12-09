"""MobileCLIP-S2 이미지 인코더(fp32 ONNX)의 큰 가중치를 fp16으로 저장해 용량을 절반으로 줄인다.

실행 시 Cast(fp16 -> fp32)로 되돌리므로 계산은 fp32 그대로이고, 기기별 fp16 연산 지원 여부와 무관하다.
(Xenova가 배포하는 int8/uint8/quantized 버전은 임베딩이 fp32와 거의 달라져(코사인 유사도 ~0.12) 사용하지 않는다.)

사용법: python shrink_vision_model.py <vision_model.onnx(fp32)> <출력.onnx>
  입력 모델: https://huggingface.co/Xenova/mobileclip_s2/resolve/main/onnx/vision_model.onnx
필요 패키지: onnx, numpy
"""
import sys

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper

MIN_ELEMENTS = 1024

src, dst = sys.argv[1], sys.argv[2]
model = onnx.load(src)
graph = model.graph

initializers, cast_nodes = [], []
for init in graph.initializer:
    if init.data_type == TensorProto.FLOAT and np.prod(init.dims) >= MIN_ELEMENTS:
        weights = numpy_helper.to_array(init)
        if np.abs(weights).max() < 60000:  # fp16 범위 안
            half = numpy_helper.from_array(weights.astype(np.float16), init.name + "_fp16")
            initializers.append(half)
            cast_nodes.append(
                helper.make_node("Cast", [half.name], [init.name], to=TensorProto.FLOAT, name="cast_" + init.name)
            )
            continue
    initializers.append(init)

nodes = list(graph.node)
del graph.initializer[:]
graph.initializer.extend(initializers)
del graph.node[:]
graph.node.extend(cast_nodes + nodes)
onnx.save(model, dst)
print(f"saved {dst}: {len(cast_nodes)} weights converted to fp16")
