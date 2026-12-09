# V-STYLE 릴리스(R8) 규칙. 네이티브(JNI)와 리플렉션으로 접근되는 라이브러리는 이름이 바뀌면 안 된다.

# ONNX Runtime: JNI가 클래스/필드 이름으로 접근한다
-keep class ai.onnxruntime.** { *; }

# sherpa-onnx (STT): JNI 바인딩
-keep class com.k2fsa.sherpa.onnx.** { *; }

# LiteRT-LM / MediaPipe / Google AI Edge: 네이티브 코드와 프로토버프가 이름으로 접근한다
-keep class com.google.ai.edge.** { *; }
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.ai.edge.**
-dontwarn com.google.mediapipe.**

# ML Kit GenAI / 텍스트 인식은 라이브러리가 자체 consumer 규칙을 제공한다
# Room, kotlinx.serialization, CameraX, Compose도 마찬가지다

# 스택트레이스를 읽을 수 있게 줄 번호는 남긴다
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# 누락된 선택적 의존성 경고 무시
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
