package ru.jarvis.mobile;

import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;
import net.ladenthin.llama.LlamaModel;
import net.ladenthin.llama.ModelParameters;
import net.ladenthin.llama.InferenceParameters;

final class GgufEngine implements AutoCloseable {
    private final LlamaModel model;
    private final boolean qwen3;
    GgufEngine(File f){
        qwen3=f.getName().equals("qwen3.gguf");
        ModelParameters params=new ModelParameters().setModel(f.getAbsolutePath()).setGpuLayers(0).setCtxSize(4096);
        model=new LlamaModel(params);
    }
    private static String safe(String s){return s.replace("<|im_start|>"," ").replace("<|im_end|>"," ").replace("<|endoftext|>"," ");}
    private static String block(String role,String text){return "<|im_start|>"+role+"\n"+safe(text)+"<|im_end|>\n";}
    String answer(String system,JSONArray history,String question,boolean coding){
        String head=block("system",system), tail=block("user",question+(qwen3?"\n/no_think":""))+"<|im_start|>assistant\n";
        if(qwen3)tail+="<think>\n\n</think>\n\n";
        String prior="";
        // Conservative character budget for a 4096-token context. Drop old whole turns first.
        for(int i=history.length()-2;i>=0;i-=2){
            JSONObject u=history.optJSONObject(i),a=history.optJSONObject(i+1);
            if(u==null||a==null||!"user".equals(u.optString("role"))||!"assistant".equals(a.optString("role")))break;
            String candidate=block("user",u.optString("text"))+block("assistant",a.optString("text"))+prior;
            if(head.length()+candidate.length()+tail.length()>5000)break;
            prior=candidate;
        }
        String text=model.complete(new InferenceParameters(head+prior+tail).setNPredict(coding?1024:512).setTemperature(coding?0.25f:0.65f));
        int end=text.indexOf("<|im_end|>");if(end>=0)text=text.substring(0,end);
        end=text.indexOf("<|im_start|>");if(end>=0)text=text.substring(0,end);
        text=text.replace("<|endoftext|>","").replaceAll("(?s)<think>.*?</think>","").trim();
        if(text.isEmpty())throw new IllegalStateException("GGUF не вернула текст");
        return text;
    }
    public void close(){model.close();}
}
