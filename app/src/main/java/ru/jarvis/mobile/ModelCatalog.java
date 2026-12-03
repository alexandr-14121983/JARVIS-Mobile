package ru.jarvis.mobile;

import java.io.File;
import java.util.Locale;

final class ModelCatalog {
    static final class Entry {
        final String label, name, url, diskName;
        final long maxBytes;
        Entry(String label,String name,String url,String diskName,long maxBytes){
            this.label=label;this.name=name;this.url=url;this.diskName=diskName;this.maxBytes=maxBytes;
        }
    }
    static final Entry[] ALL={
        new Entry("Qwen 2.5 1.5B • INT8 (исходная)",ModelFiles.LLM_NAME,ModelFiles.LLM_URL,"qwen.task",1800000000L),
        new Entry("Qwen 2.5 Coder 1.5B • Q4","qwen2.5-coder-1.5b-instruct-q4_k_m.gguf","https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf","coder15.gguf",1400000000L),
        new Entry("Qwen 2.5 Coder 3B • Q4","qwen2.5-coder-3b-instruct-q4_k_m.gguf","https://huggingface.co/Qwen/Qwen2.5-Coder-3B-Instruct-GGUF/resolve/main/qwen2.5-coder-3b-instruct-q4_k_m.gguf","coder3.gguf",2300000000L),
        new Entry("Qwen 2.5 Coder 7B • Q4","Qwen2.5-Coder-7B-Instruct-Q4_K_M.gguf","https://huggingface.co/bartowski/Qwen2.5-Coder-7B-Instruct-GGUF/resolve/main/Qwen2.5-Coder-7B-Instruct-Q4_K_M.gguf","coder7.gguf",5200000000L),
        new Entry("Qwen3 4B • Q4","Qwen3-4B-Q4_K_M.gguf","https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf","qwen3.gguf",3200000000L)
    };
    static boolean coding(String question){
        return question.toLowerCase(Locale.ROOT).matches("(?s).*(код|програм|скрипт|java|python|kotlin|termux|android|функци|ошибк|html|c\\+\\+|sql|gradle|apk).*");
    }
    static int choose(ModelFiles files,int selected,String question){
        if(selected>=0 && selected<ALL.length && files.model(selected).isFile())return selected;
        int[] order=coding(question)?new int[]{2,1,3,4,0}:new int[]{4,0,2,1,3};
        for(int i:order)if(files.model(i).isFile())return i;
        return -1;
    }
}
