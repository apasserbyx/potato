using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Text;
using System.Windows.Forms;

internal static class PotatoLauncher
{
    private static readonly string[] InheritedJavaOptions = {
        "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "JDK_ALTERNATE_VM", "CLASSPATH"
    };

    [STAThread]
    private static int Main(string[] args)
    {
        var flags = new HashSet<string>(args, StringComparer.Ordinal);
        bool check = flags.Contains("--verify-runtime");
        string app = "";
        string startup = null;
        string phase = "resolve";
        try
        {
            string launcher = Path.GetFullPath(Assembly.GetExecutingAssembly().Location);
            app = Path.GetDirectoryName(launcher);
            string java = Path.Combine(app, "runtime", "bin", "java.exe");
            string jars = Path.Combine(app, "app");
            string native = Path.Combine(jars, "native");
            phase = "distribution";
            Require(java, "runtime/bin/java.exe");
            Require(Path.Combine(app, "runtime", "bin", "server", "jvm.dll"), "runtime/bin/server/jvm.dll");
            Require(Path.Combine(jars, "desktop.jar"), "app/desktop.jar");
            Require(Path.Combine(native, "sqlitejdbc.dll"), "app/native/sqlitejdbc.dll");

            var launch = new List<string>();
            phase = "profile";
            if (check) launch.Add("-version");
            else
            {
                string home = Environment.GetEnvironmentVariable("LOCALAPPDATA");
                if (String.IsNullOrWhiteSpace(home)) home = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
                string profile = flags.Contains("--portable") ? Path.Combine(app, "PotatoData") : Path.Combine(home, "Potato");
                startup = Path.Combine(profile, "startup");
                string runtimeTemp = Path.Combine(startup, "temp");
                Directory.CreateDirectory(runtimeTemp);
                launch.Add("-Dfile.encoding=UTF-8");
                launch.Add("-Djpackage.app-version=" + WindowsReleaseVersion.Value);
                launch.Add("-Djpackage.app-path=" + launcher);
                launch.Add("-Djava.io.tmpdir=" + runtimeTemp);
                launch.Add("-XX:ErrorFile=" + Path.Combine(startup, "jvm-error-%p.log"));
                launch.Add("-Dorg.sqlite.lib.path=" + native);
                launch.Add("-cp");
                launch.Add(Path.Combine(jars, "*"));
                launch.Add("com.potato.desktop.MainKt");
                if (flags.Contains("--portable")) launch.Add("--portable");
            }

            var options = new ProcessStartInfo {
                FileName = java,
                Arguments = String.Join(" ", launch.ConvertAll(Quote).ToArray()),
                WorkingDirectory = app,
                CreateNoWindow = true,
                UseShellExecute = false,
                RedirectStandardError = true,
                RedirectStandardOutput = true,
                StandardErrorEncoding = Encoding.UTF8,
                StandardOutputEncoding = Encoding.UTF8
            };
            foreach (string variable in InheritedJavaOptions) options.EnvironmentVariables.Remove(variable);
            // Alter the child only; leave system-wide/user environment settings untouched.
            if (!check)
            {
                string temp = Path.Combine(startup, "temp");
                options.EnvironmentVariables["TEMP"] = temp;
                options.EnvironmentVariables["TMP"] = temp;
            }

            phase = "start-java";
            var stderr = new StringBuilder();
            var stdout = new StringBuilder();
            using (var child = new Process { StartInfo = options })
            {
                child.ErrorDataReceived += (s, e) => Capture(stderr, e.Data);
                child.OutputDataReceived += (s, e) => Capture(stdout, e.Data);
                if (!child.Start()) throw new IOException("Windows 未能启动内置 Java 进程。");
                child.BeginOutputReadLine();
                child.BeginErrorReadLine();
                phase = "java-exit";
                child.WaitForExit();
                if (child.ExitCode != 0)
                {
                    string detail = "Java exit " + child.ExitCode + Environment.NewLine + stderr.ToString() + stdout.ToString();
                    Report(phase, startup, detail, check);
                    return child.ExitCode;
                }
                if (check)
                {
                    Console.WriteLine(stderr.ToString() + stdout.ToString());
                    return 0;
                }
            }
            return 0;
        }
        catch (Exception err)
        {
            Report(phase, startup, err.GetType().Name + ": " + err.Message, check);
            return 1;
        }
    }

    private static void Require(string path, string expected)
    {
        if (!File.Exists(path)) throw new FileNotFoundException("缺少 " + expected + "。请完整解压或重新安装。");
    }

    private static void Capture(StringBuilder buffer, string line)
    {
        if (line == null) return;
        lock (buffer)
        {
            int remaining = 12000 - buffer.Length;
            if (remaining > 1) buffer.AppendLine(line.Substring(0, Math.Min(line.Length, remaining - 1)));
        }
    }

    // Windows CreateProcess receives a command line, not an array. Preserve spaces, quotes and terminal slashes.
    private static string Quote(string arg)
    {
        var result = new StringBuilder("\"");
        int slashes = 0;
        foreach (char c in arg)
        {
            if (c == '\\') { ++slashes; continue; }
            if (c == '"') result.Append('\\', slashes * 2 + 1);
            else if (slashes > 0) result.Append('\\', slashes);
            result.Append(c);
            slashes = 0;
        }
        return result.Append('\\', slashes * 2).Append('"').ToString();
    }

    private static void Report(string phase, string startup, string detail, bool check)
    {
        string path = null;
        if (startup != null)
        {
            try
            {
                Directory.CreateDirectory(startup);
                path = Path.Combine(startup, "launch-error.txt");
                File.WriteAllText(path, "Potato " + WindowsReleaseVersion.Value + " · " + phase + Environment.NewLine +
                    DateTimeOffset.Now.ToString("O") + Environment.NewLine + detail, new UTF8Encoding(false));
            }
            catch (Exception) { path = null; }
        }
        if (check) { Console.Error.WriteLine(phase + ": " + detail); return; }
        string message = "Potato 没能打开。启动阶段：" + phase + "。\n\n" +
            (phase == "distribution" ? detail : "请完整解压到可写目录后再打开。无需另装 Java。");
        if (path != null) message += "\n\n启动诊断已保存：" + path;
        else if (phase != "distribution") message += "\n\n" + detail.Split('\n')[0];
        MessageBox.Show(message, "Potato 启动失败", MessageBoxButtons.OK, MessageBoxIcon.Error);
    }
}
