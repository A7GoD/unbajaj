"""Build the standalone client with Android SDK tools and the local signing key."""
import os, secrets, subprocess, tempfile, zipfile
from pathlib import Path

os.chdir(Path(__file__).resolve().parent)
jdk = Path(os.environ.get('JAVA_HOME', r'C:\Program Files\Android\Android Studio\jbr')) / 'bin'
sdk = Path(os.environ.get('ANDROID_HOME', Path.home() / 'AppData/Local/Android/Sdk'))
bt = sdk / 'build-tools/36.0.0'
android = sdk / 'platforms/android-34/android.jar'
java = jdk / 'java.exe'
aapt = bt / 'aapt2.exe'
sign = [java, '--enable-native-access=ALL-UNNAMED', '-jar', bt/'lib/apksigner.jar']
release = 'UNBAJAJ_SIGNING_DIR' in os.environ
keys = Path(os.environ.get('UNBAJAJ_SIGNING_DIR', '.local'))
store = keys / 'unbajaj.p12'
password = keys / 'password'
apk = 'unbajaj-v2.apk' if release else 'unbajaj-debug.apk'

def run(*args):
    subprocess.run(args, check=True)

if not release and not store.exists():
    keys.mkdir(exist_ok=True)
    password.write_text(secrets.token_hex(24))
    run(jdk/'keytool.exe', '-genkeypair', '-alias', 'debug', '-keystore', store,
        '-storepass:file', password, '-keyalg', 'RSA', '-validity', '3650', '-dname', 'CN=Local Debug')

with tempfile.TemporaryDirectory() as path:
    tmp = Path(path)
    classes = tmp/'classes'
    run(aapt, 'compile', '--dir', 'res', '-o', tmp/'res.zip')
    run(aapt, 'link', '-I', android, '--manifest', 'AndroidManifest.xml', '--java', tmp,
        '-o', tmp/'base.apk', tmp/'res.zip')
    run(jdk/'javac.exe', '--release', '8', '-Xlint:-options', '-encoding', 'UTF-8', '-classpath',
        android, '-d', classes, 'Step.java', 'Trip.java', 'Guidance.java', 'Arrival.java', 'Packet.java', 'Dashboard.java', 'Directions.java', 'Link.java',
        'Arrows.java', 'Svg.java', 'Presence.java', 'Simulator.java', 'BikeWidget.java',
        'QuickAction.java', 'Updates.java', 'UpdateJob.java', 'Release.java', 'UpdateFile.java',
        tmp/'app/unbajaj/v2/R.java')
    tests = ['PacketTest', 'StepTest', 'GuidanceTest', 'ArrivalTest']
    run(jdk/'javac.exe', '-encoding', 'UTF-8', '-cp', classes, '-d', tmp, *[test+'.java' for test in tests])
    for test in tests:
        run(java, '-cp', f'{classes};{tmp}', 'unbajaj.' + test)
    run(java, '-cp', bt/'lib/d8.jar', 'com.android.tools.r8.D8', '--min-api', '33', '--lib', android,
        '--output', tmp, *classes.rglob('*.class'))
    with zipfile.ZipFile(tmp/'base.apk', 'a') as out:
        out.write(tmp/'classes.dex', 'classes.dex')
    run(bt/'zipalign.exe', '-f', '4', tmp/'base.apk', tmp/'aligned.apk')
    run(*sign, 'sign', '--ks', store, '--ks-pass', 'file:'+str(password),
        '--v4-signing-enabled', 'false', '--out', apk, tmp/'aligned.apk')
    run(*sign, 'verify', apk)
    run(bt/'zipalign.exe', '-c', '4', apk)
    print('Packet, parser, guidance and arrival tests passed. Verified', apk, Path(apk).stat().st_size, 'bytes')
