package dev.kamionki.phonon.engine;

/**
 * Duck-interface implemented by SoundEngineMixin to push real-time volume and pitch
 * changes to currently playing OpenAL channels without waiting for new sounds to spawn.
 */
public interface PhononSoundEngineAccess {
    void phonon$syncActiveChannelsNow();
}
