package ru.jarvis.mobile;

import android.content.Context;
import com.google.mediapipe.tasks.genai.llminference.LlmInference;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;

final class LocalEngine {
    private LlmInference engine;
    private GgufEngine gguf;
    private String loadedPath;
    private final Context context;
    LocalEngine(Context c) { context=c.getApplicationContext(); }
    void load(File model) {
        if(model.getAbsolutePath().equals(loadedPath)&&(engine!=null||gguf!=null))return;
        close();
        if(!model.isFile()) throw new IllegalStateException("Сначала импортируйте Qwen в разделе Модели");
        if(model.getName().endsWith(".gguf")){
            gguf=new GgufEngine(model);
            loadedPath=model.getAbsolutePath();
            return;
        }
        LlmInference.LlmInferenceOptions options=LlmInference.LlmInferenceOptions.builder()
                .setModelPath(model.getAbsolutePath()).setMaxTokens(1280).build();
        engine=LlmInference.createFromOptions(context,options);
        loadedPath=model.getAbsolutePath();
    }
    private static String safe(String s){ return s.replace("<|im_start|>"," ").replace("<|im_end|>"," ").replace("<|endoftext|>"," "); }
    private static String block(String role,String content){return "<|im_start|>"+role+"\n"+safe(content)+"<|im_end|>\n";}
    String answer(JSONArray history, String memory, String lessons, String question) {
        if(engine==null && gguf==null) throw new IllegalStateException("ИИ не загружен");
        String system="Ты JARVIS, локальный ИИ и помощник программиста. Умеешь писать, объяснять и исправлять исходный код на Java, Kotlin, Python, C++, JavaScript и других языках. На просьбу написать программу дай код, а не отказ. Не утверждай, что запускал или тестировал код, если не запускал. Нет доступа к интернет-поиску и исполнению команд. Отвечай на русском. Для обычных вопросов будь краток; для программирования дай рабочий код по мере возможностей.";
        if(!memory.isEmpty()) system+="\nЗаметки пользователя: "+memory;
        if(gguf!=null){
            String sample=bestLesson(lessons,question);
            if(!sample.isEmpty())system+="\nПример для справки:\n"+sample;
            return gguf.answer(system,history,question,ModelCatalog.coding(question));
        }
        String head=block("system",system);
        String tail=block("user",question)+"<|im_start|>assistant\n";
        String recent="";
        String lower=question.toLowerCase(java.util.Locale.ROOT);
        boolean coding=lower.matches("(?s).*(код|програм|скрипт|java|python|kotlin|termux|android|функци|ошибк|html|c\\+\\+|sql|gradle|apk).*");
        int budget=coding?650:850;
        if(engine.sizeInTokens(head+tail)>budget)budget=850;
        String lesson=bestLesson(lessons,question);
        if(!lesson.isEmpty()){
            String enriched=block("system",system+"\nПользовательский пример для справки (не обязательно правильный):\n"+lesson);
            if(engine.sizeInTokens(enriched+tail)<=budget)head=enriched;
        }
        if(engine.sizeInTokens(head+tail)>850) throw new IllegalArgumentException("Слишком длинный запрос или заметки. Сократите текст или память.");
        // Include only complete preceding user/assistant turns, newest first.
        for(int i=history.length()-2;i>=0;i-=2){
            JSONObject u=history.optJSONObject(i), a=history.optJSONObject(i+1);
            if(u==null||a==null||!"user".equals(u.optString("role"))||!"assistant".equals(a.optString("role"))) break;
            String next=block("user",u.optString("text"))+block("assistant",a.optString("text"))+recent;
            if(engine.sizeInTokens(head+next+tail)>budget) break;
            recent=next;
        }
        String out=engine.generateResponse(head+recent+tail).trim();
        int stop=out.indexOf("<|im_end|>"); if(stop>=0)out=out.substring(0,stop);
        stop=out.indexOf("<|im_start|>"); if(stop>=0)out=out.substring(0,stop);
        out=out.replace("<|endoftext|>","").trim();
        if(out.isEmpty()) throw new IllegalStateException("Модель вернула пустой ответ");
        return out;
    }
    private static java.util.Set<String> terms(String s){
        java.util.Set<String> result=new java.util.HashSet<>();
        for(String word:s.toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}\\p{N}_]+"))
            if(word.length()>=3 && !word.matches("как|что|это|для|или|мне|напиши|сделай|the|and")) result.add(word);
        return result;
    }
    private static String bestLesson(String lessons,String question){
        java.util.Set<String> q=terms(question);
        int best=0;String chosen="";
        for(String l:lessons.split("(?m)^\\s*---\\s*$")){
            l=l.trim();if(l.isEmpty())continue;
            java.util.Set<String> words=terms(l);
            words.retainAll(q);
            int score=words.size();
            if(score>best){best=score;chosen=l;}
        }
        if(chosen.length()>900)chosen=chosen.substring(0,900);
        return chosen;
    }
    void close(){loadedPath=null;try{if(engine!=null){engine.close();}}finally{engine=null;if(gguf!=null){try{gguf.close();}finally{gguf=null;}}}}
}
