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
    static void checkLibraries() throws IOException {
        try{Class.forName("com.sun.jna.Native");Class.forName("org.vosk.LibVosk");}
        catch(Throwable e){throw new IOException("Vosk/JNA: "+e.getClass().getSimpleName()+": "+e.getMessage(),e);}
    }
    String listen(File modelDir, Partial partial) throws Exception { return listen(modelDir, partial, false); }
    String listen(File modelDir, Partial partial, boolean wake) throws Exception {
        if(stop)return "";
        checkLibraries();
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
            partial.update(wake?"Жду: Джарвис":"Говорите…");
            long until=wake?Long.MAX_VALUE:SystemClock.elapsedRealtime()+16000;
            boolean armed=false;
            short[] buffer=new short[1600];
            while(!stop && SystemClock.elapsedRealtime()<until){
                int n=audio.read(buffer,0,buffer.length);
                if(n<0) throw new IOException("Ошибка микрофона: "+n);
                if(n==0)continue;
                if(r.acceptWaveForm(buffer,n)) {
                    String text=new JSONObject(r.getResult()).optString("text").trim();
                    if(!text.isEmpty()) {
                        if(!wake || armed) return text;
                        String[] words=text.toLowerCase(java.util.Locale.ROOT).replace('ё','е').split("\\s+");
                        for(int i=0;i<words.length;i++){
                            if(words[i].matches("джарвис|джервис|джар вис|жарвис|джарвису|джарвеса|jarvis") ||
                               (i+1<words.length && words[i].equals("джар") && words[i+1].equals("вис"))){
                                int from=i+1;
                                if(words[i].equals("джар"))from++;
                                StringBuilder cmd=new StringBuilder();
                                for(int j=from;j<words.length;j++){if(cmd.length()>0)cmd.append(' ');cmd.append(words[j]);}
                                if(cmd.length()>0)return cmd.toString();
                                armed=true;until=SystemClock.elapsedRealtime()+12000;
                                partial.update("Слушаю команду…");
                                break;
                            }
                        }
                    }
                } else {
                    String text=new JSONObject(r.getPartialResult()).optString("partial");
                    if(!text.isEmpty() && (!wake || armed)) partial.update(text);
                }
            }
            if(wake && (!armed || stop))return "";
            return new JSONObject(r.getFinalResult()).optString("text").trim();
        } finally {
            if(audio!=null){try{audio.stop();}catch(Exception ignored){} audio.release();}
            if(r!=null)r.close(); if(model!=null)model.close();
        }
    }
}
