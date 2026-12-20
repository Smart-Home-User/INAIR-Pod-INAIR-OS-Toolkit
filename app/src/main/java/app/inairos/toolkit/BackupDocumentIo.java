package app.inairos.toolkit;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** One user-selected document, bounded content, cancellable streams, no retained URI grant. */
final class BackupDocumentIo implements Closeable {
    private final CancellationSignal signal=new CancellationSignal();
    private final AtomicBoolean cancelled=new AtomicBoolean();
    private final AtomicReference<Closeable> active=new AtomicReference<>();
    private <T extends Closeable>T own(T stream)throws IOException{
        active.set(stream);if(cancelled.get()){close();throw new IOException("Cancelled");}return stream;
    }
    byte[] read(ContentResolver resolver,Uri uri)throws IOException {
        try(ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"r",signal)){
            if(fd==null)throw new IOException("Unavailable document");
            try(InputStream in=own(new ParcelFileDescriptor.AutoCloseInputStream(fd))){return readBounded(in);}
            finally{active.set(null);}
        }
    }
    boolean isEmptyOrNew(ContentResolver resolver, Uri uri) throws IOException {
        try (ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"r",signal)) {
            if (fd==null) throw new IOException("Cannot check target");
            long size=fd.getStatSize();
            if (size>=0) return size==0;
            try (InputStream in=own(new ParcelFileDescriptor.AutoCloseInputStream(fd))) {
                return in.read()==-1;
            } finally {active.set(null);}
        } catch (java.io.FileNotFoundException missing) {
            // A create-document provider can defer materializing the new file until the first write.
            return true;
        }
    }
    static byte[] readBounded(InputStream in)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int read;
        while((read=in.read(buffer))!=-1){if(out.size()+read>BackupEnvelope.MAX_BYTES)throw new IOException("Backup too large");out.write(buffer,0,read);}
        byte[] data=out.toByteArray();
        checkLength(data);
        return data;
    }
    void write(ContentResolver resolver,Uri uri,byte[] bytes)throws IOException{
        checkLength(bytes);
        try(ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"wt",signal)){
            if(fd==null)throw new IOException("Unavailable document");
            try(OutputStream out=own(new ParcelFileDescriptor.AutoCloseOutputStream(fd))){out.write(bytes);out.flush();}
            finally{active.set(null);}
        }
    }
    private static void checkLength(byte[] data) throws IOException {
        if (data == null || data.length > (BackupEnvelope.isProtected(data) ? BackupEnvelope.MAX_BYTES : SettingsBackup.MAX_BYTES))
            throw new IOException("Invalid backup size");
    }
    @Override public void close(){cancelled.set(true);signal.cancel();Closeable stream=active.getAndSet(null);if(stream!=null)try{stream.close();}catch(IOException ignored){}}
}
