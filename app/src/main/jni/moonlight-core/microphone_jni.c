// Microphone for Foundation Sunshine: Opus encoding of the captured PCM and the hand-off to
// moonlight-common-c. The Java side (heokami.mic.MicrophoneStreamer) owns the AudioRecord.

#include <Limelight.h>
#include <jni.h>
#include <stdbool.h>
#include <pthread.h>
#include <opus.h>

#define MIC_SAMPLE_RATE 48000
#define MIC_FRAME_SAMPLES 960   // 20 ms
#define MIC_MAX_PACKET 1200

static pthread_mutex_t encoderLock = PTHREAD_MUTEX_INITIALIZER;
static OpusEncoder* encoder;
bool MicrophoneRequested;
bool Ds5OutputOffered;

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_setDs5OutputOffered(JNIEnv *env, jclass clazz, jboolean offered) {
    Ds5OutputOffered = offered;
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_setMicrophoneRequested(JNIEnv *env, jclass clazz, jboolean requested) {
    MicrophoneRequested = requested;
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_hasMicrophoneStream(JNIEnv *env, jclass clazz) {
    return LiHasMicrophoneStream() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_startMicrophoneEncoder(JNIEnv *env, jclass clazz, jint bitrate) {
    int err = 0;
    pthread_mutex_lock(&encoderLock);
    if (encoder == NULL) {
        encoder = opus_encoder_create(MIC_SAMPLE_RATE, 1, OPUS_APPLICATION_VOIP, &err);
        if (encoder != NULL) {
            opus_encoder_ctl(encoder, OPUS_SET_BITRATE(bitrate));
            opus_encoder_ctl(encoder, OPUS_SET_INBAND_FEC(1));
            opus_encoder_ctl(encoder, OPUS_SET_PACKET_LOSS_PERC(10));
            opus_encoder_ctl(encoder, OPUS_SET_SIGNAL(OPUS_SIGNAL_VOICE));
            opus_encoder_ctl(encoder, OPUS_SET_COMPLEXITY(5));
        }
    }
    pthread_mutex_unlock(&encoderLock);
    return encoder != NULL ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_stopMicrophoneEncoder(JNIEnv *env, jclass clazz) {
    pthread_mutex_lock(&encoderLock);
    if (encoder != NULL) {
        opus_encoder_destroy(encoder);
        encoder = NULL;
    }
    pthread_mutex_unlock(&encoderLock);
}

// Encodes one 20 ms frame (960 mono samples) and sends it. Returns the Opus bytes sent, or a
// negative value when nothing was sent.
JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMicrophonePcm(JNIEnv *env, jclass clazz, jshortArray pcm) {
    unsigned char packet[MIC_MAX_PACKET];
    jshort samples[MIC_FRAME_SAMPLES];
    int length;

    if ((*env)->GetArrayLength(env, pcm) < MIC_FRAME_SAMPLES) {
        return -1;
    }
    (*env)->GetShortArrayRegion(env, pcm, 0, MIC_FRAME_SAMPLES, samples);

    pthread_mutex_lock(&encoderLock);
    if (encoder == NULL) {
        pthread_mutex_unlock(&encoderLock);
        return -1;
    }
    length = opus_encode(encoder, samples, MIC_FRAME_SAMPLES, packet, sizeof(packet));
    pthread_mutex_unlock(&encoderLock);
    if (length <= 0) {
        return -1;
    }
    return LiSendMicrophoneOpusData(packet, length) == 0 ? length : -2;
}
