package ru.jarvis.mobile;

import android.media.AudioRecord;
import android.media.AudioFormat;
import android.media.MediaRecorder;
import android.os.SystemClock;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import java.io.File;
import java.io.IOException;

final class OfflineVoice {
    volatile boolean stop;
    interface Partial { void update(String text); }
    String listen(File modelDir, Partial partial) throws Exception {
        final int hz=16000;
        int min=AudioRecord.getMinBufferSize(hz,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(min<=0) throw new IOException("Микрофон не поддерживает 16 кГц");
        AudioRecord audio=null;
        Model model=null; Recognizer r=null;
        try {
            model=new Model(modelDir.getAbsolutePath());
            r=new Recognizer(model,hz);
            if(stop)return "";
            audio=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,hz,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min*2,6400));
            if(audio.getState()!=AudioRecord.STATE_INITIALIZED) throw new IOException("Микрофон недоступен");
            audio.startRecording();
            partial.update("Говорите…");
            long until=SystemClock.elapsedRealtime()+16000;
            short[] buffer=new short[1600];
            while(!stop && SystemClock.elapsedRealtime()<until){
                int n=audio.read(buffer,0,buffer.length);
                if(n<0) throw new IOException("Ошибка микрофона: "+n);
                if(n==0)continue;
                if(r.acceptWaveForm(buffer,n)) {
                    String text=new JSONObject(r.getResult()).optString("text").trim();
                    if(!text.isEmpty()) return text;
                } else {
                    String text=new JSONObject(r.getPartialResult()).optString("partial");
                    if(!text.isEmpty()) partial.update(text);
                }
            }
            return new JSONObject(r.getFinalResult()).optString("text").trim();
        } finally {
            if(audio!=null){try{audio.stop();}catch(Exception ignored){} audio.release();}
            if(r!=null)r.close(); if(model!=null)model.close();
        }
    }
}
