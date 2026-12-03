package ru.jarvis.mobile;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class ModelFiles {
    static final String LLM_NAME = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task";
    static final String LLM_URL = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/" + LLM_NAME;
    static final String LLM_SHA = "8d867a7c93a6acf2892f08e0174e2f6f351ad256b7e3cfb6d6cd9c89794b42e0";
    static final String VOICE_URL = "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip";
    interface Progress { void report(String text); }
    private final Context context;
    ModelFiles(Context c) { context = c.getApplicationContext(); }
    File dir() { File d = new File(context.getFilesDir(), "models"); d.mkdirs(); return d; }
    File llm() { return model(0); }
    File model(int id){return new File(dir(),ModelCatalog.ALL[id].diskName);}
    boolean hasAny(){for(int i=0;i<ModelCatalog.ALL.length;i++)if(model(i).isFile())return true;return false;}
    void importModel(int id,Uri uri,Progress p) throws Exception {
        if(id==0){importLlm(uri,p);return;}
        ModelCatalog.Entry e=ModelCatalog.ALL[id];
        File tmp=new File(dir(),e.diskName+".part");
        tmp.delete();
        if(dir().getUsableSpace()<e.maxBytes)throw new IOException("Недостаточно места для копии модели: нужно до "+e.maxBytes/1000000+" МБ");
        long n=0,tick=0;
        try{
            try(InputStream in=new BufferedInputStream(open(uri));FileOutputStream out=new FileOutputStream(tmp)){
                byte[] magic=new byte[4];
                new DataInputStream(in).readFully(magic);
                if(magic[0]!='G'||magic[1]!='G'||magic[2]!='U'||magic[3]!='F')throw new IOException("Нужен файл GGUF, а не архив или HTML");
                out.write(magic);n=4;byte[] b=new byte[1024*1024];int k;
                while((k=in.read(b))!=-1){n+=k;if(n>e.maxBytes)throw new IOException("Файл слишком большой для выбранной модели");out.write(b,0,k);if(n-tick>32L*1024*1024){tick=n;p.report("Копирование "+e.label+": "+n/1000000+" МБ");}}
                out.getFD().sync();
            }
            if(n<e.maxBytes/2)throw new IOException("Файл неполный или не соответствует выбранной модели");
            android.system.Os.rename(tmp.getAbsolutePath(),model(id).getAbsolutePath());
        } finally {tmp.delete();}
    }
    File voice() { return new File(dir(), "vosk-ru"); }
    boolean hasVoice() { return validVoice(voice()); }
    private static boolean validVoice(File f) {
        return new File(f,"am/final.mdl").isFile() && new File(f,"conf/model.conf").isFile() && new File(f,"graph").isDirectory();
    }
    private InputStream open(Uri uri) throws IOException {
        InputStream s = context.getContentResolver().openInputStream(uri);
        if (s == null) throw new IOException("Файл не открывается");
        return s;
    }
    void importLlm(Uri uri, Progress p) throws Exception {
        File tmp = new File(dir(), "qwen.part"); tmp.delete();
        if (dir().getUsableSpace() < 1750000000L) throw new IOException("Освободите не менее 1,8 ГБ для копии модели");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        long n = 0, tick = 0;
        try {
            try (InputStream in = open(uri); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] b = new byte[1024*1024]; int k;
                while ((k = in.read(b)) != -1) {
                    n += k; if (n > 1800000000L) throw new IOException("Выбран другой файл модели");
                    out.write(b,0,k); sha.update(b,0,k);
                    if (n-tick > 32*1024*1024L) { tick=n; p.report("Копирование Qwen: " + n/1000000 + " МБ"); }
                }
                out.getFD().sync();
            }
            StringBuilder hex = new StringBuilder();
            for(byte b:sha.digest()) hex.append(String.format(java.util.Locale.US,"%02x",b&255));
            if(!LLM_SHA.equals(hex.toString())) throw new IOException("SHA-256 не совпадает. Скачайте именно Qwen из меню приложения");
            // Same filesystem, atomic replacement of a previously verified model.
            android.system.Os.rename(tmp.getAbsolutePath(), llm().getAbsolutePath());
        } finally { tmp.delete(); }
    }
    void importVoice(Uri uri, Progress p) throws IOException {
        File temp = new File(dir(), "voice-import"); delete(temp); temp.mkdirs();
        File old = new File(dir(), "voice-old");
        if (old.exists() && !voice().exists()) old.renameTo(voice());
        delete(old);
        long total=0; int entries=0;
        try {
            try(ZipInputStream zip = new ZipInputStream(new BufferedInputStream(open(uri)))) {
                ZipEntry e; byte[] b = new byte[65536];
                String prefix = temp.getCanonicalPath()+File.separator;
                while((e=zip.getNextEntry())!=null) {
                    if (++entries>5000) throw new IOException("Слишком много файлов");
                    File dest = new File(temp,e.getName());
                    if (!dest.getCanonicalPath().startsWith(prefix)) throw new IOException("Небезопасный путь в архиве");
                    if(e.isDirectory()) dest.mkdirs();
                    else {
                        dest.getParentFile().mkdirs();
                        try(FileOutputStream out = new FileOutputStream(dest)) {
                            int k; while((k=zip.read(b))!=-1) {
                                total+=k; if(total>500L*1024*1024) throw new IOException("Архив слишком большой");
                                out.write(b,0,k);
                            }
                        }
                    }
                    zip.closeEntry();
                    if(entries%8==0) p.report("Распаковка речи: "+total/1000000+" МБ");
                }
            }
            File candidate = temp;
            if(!validVoice(candidate)) {
                File[] children=temp.listFiles(); candidate=null;
                if(children!=null) for(File f:children) if(validVoice(f)){candidate=f;break;}
            }
            if(candidate==null || !validVoice(candidate)) throw new IOException("Не найдена модель Vosk small ru");
            if(voice().exists() && !voice().renameTo(old)) throw new IOException("Не удалось заменить старую модель");
            if(!candidate.renameTo(voice())) { old.renameTo(voice()); throw new IOException("Не удалось установить модель"); }
            delete(old);
        } finally { delete(temp); }
    }
    static void delete(File f) { if(f.isDirectory()){File[] a=f.listFiles();if(a!=null)for(File c:a)delete(c);} f.delete(); }
}
