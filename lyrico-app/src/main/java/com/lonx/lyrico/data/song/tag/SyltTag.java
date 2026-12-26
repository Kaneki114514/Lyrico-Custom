package com.lonx.lyrico.data.song.tag;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Fixed-size edits only. Never move audio, artwork chunks or RIFF boundaries. */
public final class SyltTag {
    public interface Reader { byte[] read(long offset, int count) throws IOException; }
    public final long offset;
    public final byte[] bytes;
    private final int version;
    private final List<Frame> frames = new ArrayList<>();

    private static int size(byte[] b, int p, boolean sync) {
        long n=0;
        for (int i=0;i<4;i++) {
            int x=b[p+i]&255;
            if(sync && x>=128) throw new IllegalArgumentException("ID3 size");
            n=(n<<(sync?7:8)) + x;
        }
        if(n>Integer.MAX_VALUE) throw new IllegalArgumentException("ID3 size");
        return (int)n;
    }
    private static String id(byte[] b,int p) {
        return new String(b,p,4,StandardCharsets.ISO_8859_1);
    }
    public static SyltTag find(Reader r) throws IOException {
        return find(r, false);
    }
    public static SyltTag find(Reader r, boolean includePlain) throws IOException {
        byte[] h=r.read(0,12);
        long p=0;
        if(id(h,0).equals("RIFF") && id(h,8).equals("WAVE")) {
            long end=8L+little(h);
            p=12;
            for(int i=0;i<4096 && p+8<=end;i++) {
                byte[] chunk=r.read(p,8);
                long n=little(chunk);
                if(p+8+n>end) return null;
                if(id(chunk,0).equalsIgnoreCase("id3 ")) {
                    if(n<10) return null;
                    p+=8;
                    h=r.read(p,10);
                    if(10L+size(h,6,true)>n) return null;
                    break;
                }
                p+=8+n+(n&1);
            }
        }
        if(h[0]!='I'||h[1]!='D'||h[2]!='3'||(h[3]!=3&&h[3]!=4)||h[5]!=0) return null;
        int n=size(h,6,true);
        if(n>32*1024*1024) return null;
        SyltTag tag=new SyltTag(p+10,r.read(p+10,n),h[3],includePlain);
        return tag.frames.isEmpty()?null:tag;
    }
    private static long little(byte[] b) {
        return (b[4]&255L)|((b[5]&255L)<<8)|((b[6]&255L)<<16)|((b[7]&255L)<<24);
    }
    private SyltTag(long offset,byte[] b,int v,boolean includePlain) throws IOException {
        this.offset=offset; bytes=b; version=v;
        int p=0;
        while(p<b.length && b[p]!=0) {
            if(b.length-p<10) throw new IOException("ID3 header");
            int n=size(b,p+4,v==4);
            if(n>b.length-p-10) throw new IOException("ID3 frame");
            if(id(b,p).equals("SYLT") && n>=7 && b[p+8]==0 && b[p+9]==0 &&
                b[p+15]==1 && (b[p+14]==1||b[p+14]==2))
                frames.add(new Frame(b,p,p+10+n,false));
            if(includePlain && id(b,p).equals("USLT")) {
                if(n<5 || b[p+8]!=0 || b[p+9]!=0) throw new IOException("Unsupported USLT frame");
                Frame frame=new Frame(b,p,p+10+n,true);
                if(!frame.text.isEmpty()) frames.add(frame);
            }
            p+=10+n;
        }
        while(p<b.length) if(b[p++]!=0) throw new IOException("ID3 padding");
    }
    public List<String> texts() {
        List<String> result=new ArrayList<>();
        for(Frame f:frames) result.add(f.text);
        return result;
    }
    public List<String> keys() {
        List<String> result=new ArrayList<>();
        for(Frame f:frames) result.add(f.key);
        return result;
    }
    public byte[] replace(List<String> edits) throws IOException {
        if(edits.size()!=frames.size()) throw new IOException("同步歌词数量已变化，请重新打开");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        int p=0;
        for(int i=0;i<frames.size();i++) {
            Frame f=frames.get(i);
            out.write(bytes,p,f.start-p);
            String edit=edits.get(i);
            if(edit.equals(f.text)) out.write(bytes,f.start,f.end-f.start);
            else if(!edit.isEmpty()) {
                byte[] body=f.encode(edit);
                out.write(bytes,f.start,4);
                int bits=version==4?7:8;
                for(int j=3;j>=0;j--) out.write((body.length>>>(j*bits))&((1<<bits)-1));
                out.write(0);out.write(0);out.write(body);
            }
            p=f.end;
        }
        // Trailing zero bytes may belong to a binary frame. Count the entire frame.
        int q=p;
        while(q<bytes.length && bytes[q]!=0) q+=10+size(bytes,q+4,version==4);
        out.write(bytes,p,q-p);
        if(out.size()>bytes.length) throw new IOException("同步歌词超出标签可用空间，请缩短后保存");
        return Arrays.copyOf(out.toByteArray(),bytes.length);
    }
    private static final class Frame {
        final int start,end;
        final String text,key;
        final byte[] prefix;
        final Charset charset;
        final int width;
        final boolean plain;
        Frame(byte[] b,int s,int e,boolean plain) throws IOException {
            this.plain=plain;
            start=s;end=e;
            int enc=b[s+10]&255;
            if(enc>3) throw new IOException("SYLT encoding");
            width=(enc==1||enc==2)?2:1;
            charset=new Charset[]{StandardCharsets.ISO_8859_1,StandardCharsets.UTF_16,
                StandardCharsets.UTF_16BE,StandardCharsets.UTF_8}[enc];
            int p=s+(plain?14:16);
            int z=stop(b,p);
            key=new String(b,s+11,3,StandardCharsets.ISO_8859_1)+"/"+(plain?"USLT":Byte.toString(b[s+14]))+"/"+decode(b,p,z);
            p=z+width;
            prefix=Arrays.copyOfRange(b,s+10,p);
            if(plain) {
                int endText=e;
                while(endText-p>=width && b[endText-1]==0 && (width==1 || b[endText-2]==0)) endText-=width;
                text=decode(b,p,endText);
                if(text.indexOf(0)>=0) throw new IOException("USLT contains multiple values");
                return;
            }
            StringBuilder lines=new StringBuilder();
            while(p<e) {
                z=stop(b,p);
                String t=decode(b,p,z);
                p=z+width;
                if(e-p<4) throw new IOException("SYLT time");
                long time=ByteBuffer.wrap(b,p,4).getInt()&0xffffffffL;
                p+=4;
                if(lines.length()>0) lines.append('\n');
                lines.append('[').append(time).append(']').append(t.replace("\\","\\\\")
                    .replace("\r","\\r").replace("\n","\\n"));
            }
            text=lines.toString();
        }
        int stop(byte[] b,int p) throws IOException {
            for(;p+width<=end;p+=width)
                if(b[p]==0 && (width==1||b[p+1]==0)) return p;
            throw new IOException("SYLT text");
        }
        String decode(byte[] b,int p,int z) throws IOException {
            return charset.newDecoder().decode(ByteBuffer.wrap(b,p,z-p)).toString();
        }
        byte[] encode(String edit) throws IOException {
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            out.write(prefix);
            if(plain) {
                if(edit.indexOf(0)>=0 || !charset.newEncoder().canEncode(edit))
                    throw new IOException("USLT 原编码不支持此文字");
                out.write(edit.getBytes(charset));
                return out.toByteArray();
            }
            long prev=-1;
            for(String line:edit.split("\n",-1)) {
                int close=line.indexOf(']');
                if(!line.startsWith("[")||close<2||close>11||!line.substring(1,close).matches("[0-9]+"))
                    throw new IOException("同步歌词每行应为 [时间]文字");
                long time=Long.parseLong(line.substring(1,close));
                if(time<prev||time>0xffffffffL) throw new IOException("同步歌词时间须递增或相同");
                prev=time;
                StringBuilder t=new StringBuilder();
                for(int i=close+1;i<line.length();i++) {
                    char c=line.charAt(i);
                    if(c=='\\') {
                        if(++i==line.length()) throw new IOException("请检查同步歌词转义符");
                        c=line.charAt(i);
                        if(c=='n') c='\n';
                        else if(c=='r') c='\r';
                        else if(c!='\\') throw new IOException("请检查同步歌词转义符");
                    }
                    if(c==0) throw new IOException("SYLT NUL");
                    t.append(c);
                }
                if(!charset.newEncoder().canEncode(t)) throw new IOException("原歌词编码不支持此字符");
                out.write(t.toString().getBytes(charset));
                for(int i=0;i<width;i++) out.write(0);
                for(int i=3;i>=0;i--) out.write((int)(time>>>(8*i)));
            }
            return out.toByteArray();
        }
    }
}
