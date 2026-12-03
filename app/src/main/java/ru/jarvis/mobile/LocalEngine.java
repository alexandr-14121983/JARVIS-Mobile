package ru.jarvis.mobile;

import android.content.Context;
import com.google.mediapipe.tasks.genai.llminference.LlmInference;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;

final class LocalEngine {
    private LlmInference engine;
    private final Context context;
    LocalEngine(Context c) { context=c.getApplicationContext(); }
    void load(File model) {
        if(engine!=null) return;
        if(!model.isFile()) throw new IllegalStateException("Сначала импортируйте Qwen в разделе Модели");
        LlmInference.LlmInferenceOptions options=LlmInference.LlmInferenceOptions.builder()
                .setModelPath(model.getAbsolutePath()).setMaxTokens(1280).build();
        engine=LlmInference.createFromOptions(context,options);
    }
    private static String safe(String s){ return s.replace("<|im_start|>"," ").replace("<|im_end|>"," ").replace("<|endoftext|>"," "); }
    private static String block(String role,String content){return "<|im_start|>"+role+"\n"+safe(content)+"<|im_end|>\n";}
    String answer(JSONArray history, String memory, String question) {
        if(engine==null) throw new IllegalStateException("ИИ не загружен");
        String system="Ты Джарвис (JARVIS), локальный голосовой помощник. Отвечай по-русски, ясно и кратко. Не придумывай факты. Не утверждай, что выполнил действия на телефоне. Обычный ответ 2–5 предложений.";
        if(!memory.isEmpty()) system+="\nЗаметки пользователя: "+memory;
        String head=block("system",system);
        String tail=block("user",question)+"<|im_start|>assistant\n";
        String recent="";
        if(engine.sizeInTokens(head+tail)>850) throw new IllegalArgumentException("Слишком длинный запрос или заметки. Сократите текст или память.");
        // Include only complete preceding user/assistant turns, newest first.
        for(int i=history.length()-2;i>=0;i-=2){
            JSONObject u=history.optJSONObject(i), a=history.optJSONObject(i+1);
            if(u==null||a==null||!"user".equals(u.optString("role"))||!"assistant".equals(a.optString("role"))) break;
            String next=block("user",u.optString("text"))+block("assistant",a.optString("text"))+recent;
            if(engine.sizeInTokens(head+next+tail)>850) break;
            recent=next;
        }
        String out=engine.generateResponse(head+recent+tail).trim();
        int stop=out.indexOf("<|im_end|>"); if(stop>=0)out=out.substring(0,stop);
        stop=out.indexOf("<|im_start|>"); if(stop>=0)out=out.substring(0,stop);
        out=out.replace("<|endoftext|>","").trim();
        if(out.isEmpty()) throw new IllegalStateException("Модель вернула пустой ответ");
        return out;
    }
    void close(){if(engine!=null){engine.close();engine=null;}}
}
