package app.inairos.toolkit;

/** Test-package-only, emulator-only synthetic document; never included in the application APK. */
public final class BackupFixtureProvider extends android.content.ContentProvider {
    @Override public boolean onCreate(){return true;}
    @Override public android.os.ParcelFileDescriptor openFile(android.net.Uri uri,String mode)throws java.io.FileNotFoundException {
        try{String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            if(!"1".equals(qemu)||!"/synthetic.json".equals(uri.getPath())||getContext().getPackageManager().checkSignatures(android.os.Binder.getCallingUid(),android.os.Process.myUid())!=android.content.pm.PackageManager.SIGNATURE_MATCH)throw new java.io.FileNotFoundException("Isolated signed fixture only");
        }catch(java.io.FileNotFoundException blocked){throw blocked;}catch(Exception failure){throw new java.io.FileNotFoundException("Isolated fixture unavailable");}
        return android.os.ParcelFileDescriptor.open(new java.io.File(getContext().getCacheDir(),"backup-fixture.json"),android.os.ParcelFileDescriptor.parseMode(mode));
    }
    @Override public String getType(android.net.Uri uri){return "application/json";}
    @Override public android.database.Cursor query(android.net.Uri uri,String[] p,String s,String[] a,String order){return null;}
    @Override public android.net.Uri insert(android.net.Uri uri,android.content.ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(android.net.Uri uri,android.content.ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(android.net.Uri uri,String s,String[] a){throw new UnsupportedOperationException();}
}
