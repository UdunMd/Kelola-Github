#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

#include <android/log.h>
#include <jni.h>
#include <memory>

static std::shared_ptr<discordpp::Client> client;

extern "C" JNIEXPORT void JNICALL
Java_com_udun_github_DiscordPresence_nativeStart(JNIEnv *, jclass) {
    if (!client) {
        client = std::make_shared<discordpp::Client>();
        client->SetApplicationId(1585020913936638197ULL);
    }
    discordpp::Activity activity;
    activity.SetType(discordpp::ActivityTypes::Playing);
    client->UpdateRichPresence(activity, [](const discordpp::ClientResult &result) {
        if (!result.Successful()) {
            __android_log_print(ANDROID_LOG_WARN, "UdunDiscord", "%s", result.Error().c_str());
        }
    });
}

extern "C" JNIEXPORT void JNICALL
Java_com_udun_github_DiscordPresence_nativeRunCallbacks(JNIEnv *, jclass) {
    discordpp::RunCallbacks();
}
