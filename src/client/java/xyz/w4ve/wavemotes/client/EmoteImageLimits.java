package xyz.w4ve.wavemotes.client;

import java.io.IOException;

/** Bound source allocation before STB expands a compressed emote, especially GIFs. */
public final class EmoteImageLimits {
    private EmoteImageLimits() {}
    public static void validate(byte[] data) throws IOException {
        if (data.length >= 24 && data[0] == (byte)137 && data[1]=='P' && data[2]=='N' && data[3]=='G') {
            int width=big(data,16), height=big(data,20);
            dimensions(width,height); return;
        }
        if (data.length < 13 || data[0]!='G' || data[1]!='I' || data[2]!='F' || data[3]!='8')
            throw new IOException("emotes must be PNG or GIF");
        int width=little(data,6), height=little(data,8); dimensions(width,height);
        int offset=13, frames=0, flags=data[10]&255;
        if ((flags&128)!=0) offset+=3*(1<<((flags&7)+1));
        while(offset<data.length) {
            int kind=data[offset++]&255;
            if(kind==0x3B) {if(frames==0)throw new IOException("empty GIF");return;}
            if(kind==0x21) {if(offset>=data.length)break;offset++;offset=blocks(data,offset);}
            else if(kind==0x2C) {
                if(offset+9>data.length)break;
                dimensions(little(data,offset+4),little(data,offset+6));
                flags=data[offset+8]&255;offset+=9;
                if((flags&128)!=0)offset+=3*(1<<((flags&7)+1));
                offset++; // LZW minimum code size
                offset=blocks(data,offset);
                if(++frames>1024 || (long)width*height*frames>4_194_304L)
                    throw new IOException("GIF exceeds 16 MiB source pixel budget");
            } else throw new IOException("invalid GIF block");
        }
        throw new IOException("truncated GIF");
    }
    private static int blocks(byte[] data,int offset)throws IOException {
        while(offset<data.length) {
            int size=data[offset++]&255;
            if(size==0)return offset;
            if(offset+size>data.length)break;
            offset+=size;
        }
        throw new IOException("truncated GIF data");
    }
    private static void dimensions(int width,int height)throws IOException {
        if(width<1 || height<1 || width>512 || height>512)throw new IOException("emote source exceeds 512 px");
    }
    private static int little(byte[] d,int p){return (d[p]&255)|((d[p+1]&255)<<8);}
    private static int big(byte[] d,int p){return ((d[p]&255)<<24)|((d[p+1]&255)<<16)|((d[p+2]&255)<<8)|(d[p+3]&255);}
}
