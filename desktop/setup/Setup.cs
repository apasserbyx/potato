using System;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Threading.Tasks;
using System.Windows.Forms;

// Per-user installation of the exact portable distribution, with no network or elevation.
public static class PotatoSetup
{
    public static string Destination(string input)
    {
        string path = Environment.ExpandEnvironmentVariables(input.Trim().Trim('"')).Replace('/', '\\');
        if (path.Length < 3 || path[1] != ':' || path[2] != '\\' || !char.IsLetter(path[0]))
            throw new ArgumentException(@"请输入完整的本地安装路径，例如 D:\Apps\Potato。");
        string app = Path.GetFullPath(path);
        if (app.Length <= Path.GetPathRoot(app).Length)
            throw new ArgumentException("请指定安装文件夹，不能直接使用磁盘根目录。");
        app = app.TrimEnd('\\');
        if (File.Exists(app) || (Directory.Exists(app) && Directory.EnumerateFileSystemEntries(app).Any()))
            throw new IOException("此位置已有文件，请选择空文件夹或输入新目录。已有文件不会被覆盖。");
        return app;
    }

    public static string BrowseTarget(string selected)
    {
        string folder = Path.GetFullPath(selected);
        if (folder.Length > Path.GetPathRoot(folder).Length &&
            (!Directory.EnumerateFileSystemEntries(folder).Any() ||
             string.Equals(new DirectoryInfo(folder).Name, "Potato", StringComparison.OrdinalIgnoreCase)))
            return folder;
        return Path.Combine(folder, "Potato");
    }

    public static void Extract(string destination)
    {
        string app = Destination(destination);
        string root = Path.GetDirectoryName(app);

        // Stage beside the target so an interrupted extraction cannot leave a half-installed app.
        string staging = Path.Combine(root, "Potato-install-" + Guid.NewGuid().ToString("N"));
        using (Stream data = typeof(PotatoSetup).Assembly.GetManifestResourceStream("Potato.zip"))
        using (var zip = new ZipArchive(data, ZipArchiveMode.Read))
        {
            foreach (var entry in zip.Entries)
            {
                var name = entry.FullName.Replace('\\', '/');
                if (!name.StartsWith("Potato/", StringComparison.Ordinal) ||
                    name.Contains("..") || name.Contains(":"))
                    throw new InvalidDataException("安装包路径无效。");
            }
            zip.ExtractToDirectory(staging);
        }
        var folder = Path.Combine(staging, "Potato");
        if (!File.Exists(Path.Combine(folder, "Potato.exe")) ||
            !File.Exists(Path.Combine(folder, "runtime", "bin", "server", "jvm.dll")))
            throw new InvalidDataException("文件不完整，请重新获取安装包。");
        Destination(app);
        if (Directory.Exists(app))
        {
            // Preserve the user's empty directory and its permissions. Never replace an existing file.
            foreach (string dir in Directory.GetDirectories(folder))
                Directory.Move(dir, Path.Combine(app, Path.GetFileName(dir)));
            foreach (string file in Directory.GetFiles(folder))
                File.Move(file, Path.Combine(app, Path.GetFileName(file)));
            Directory.Delete(folder, false);
        }
        else Directory.Move(folder, app);
        Directory.Delete(staging, false);
    }

    [STAThread]
    public static void Main()
    {
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        var defaultPath = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "Programs", "Potato " + WindowsReleaseVersion.Value);
        using (var form = new Form {
            Text = "安装 Potato " + WindowsReleaseVersion.Value, Font = new Font("Microsoft YaHei UI", 9F),
            StartPosition = FormStartPosition.CenterScreen, FormBorderStyle = FormBorderStyle.FixedDialog,
            MinimizeBox = false, MaximizeBox = false, AutoScaleMode = AutoScaleMode.Dpi,
            AutoScaleDimensions = new SizeF(96, 96), ClientSize = new Size(564, 286),
            BackColor = Color.FromArgb(255, 251, 243), ForeColor = Color.FromArgb(36, 31, 25),
            Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath)
        })
        {
            var title = new Label { Left = 24, Top = 18, AutoSize = true, Text = "选择安装位置",
                Font = new Font(form.Font.FontFamily, 15F, FontStyle.Bold) };
            var hint = new Label { Left = 26, Top = 60, AutoSize = true, Text = "可选择 E 盘等空目录。新版与旧版可并存；更新时请先退出旧版托盘。" };
            var path = new TextBox { Left = 28, Top = 96, Width = 416, Text = defaultPath, TabIndex = 0 };
            var browse = new Button { Left = 456, Top = 91, Width = 80, Height = 33, Text = "浏览…", TabIndex = 1 };
            var reset = new LinkLabel { Left = 26, Top = 134, AutoSize = true, Text = "恢复默认位置",
                LinkColor = Color.FromArgb(150, 89, 47), TabIndex = 2 };
            var info = new Label { Left = 26, Top = 170, Width = 510, Height = 46,
                Text = @"个人数据仍保存在 %LOCALAPPDATA%\Potato，安装位置只影响程序文件。" };
            var cancel = new Button { Left = 324, Top = 226, Width = 94, Height = 36, Text = "取消",
                DialogResult = DialogResult.Cancel, TabIndex = 4 };
            var install = new Button { Left = 430, Top = 226, Width = 106, Height = 36, Text = "开始安装",
                BackColor = Color.FromArgb(150, 89, 47), ForeColor = Color.White, FlatStyle = FlatStyle.Flat, TabIndex = 3 };
            var progress = new ProgressBar { Left = 28, Top = 238, Width = 268, Height = 12,
                Style = ProgressBarStyle.Marquee, Visible = false };
            form.Controls.AddRange(new Control[] { title, hint, path, browse, reset, info, cancel, install, progress });
            form.AcceptButton = install;
            form.CancelButton = cancel;
            reset.LinkClicked += delegate { path.Text = defaultPath; };
            browse.Click += delegate
            {
                using (var select = new FolderBrowserDialog { Description = "请选择安装位置。返回后可查看和修改最终路径。" })
                {
                    if (Directory.Exists(path.Text)) select.SelectedPath = path.Text;
                    if (select.ShowDialog(form) != DialogResult.OK) return;
                    try { path.Text = BrowseTarget(select.SelectedPath); }
                    catch (Exception e) { MessageBox.Show(form, e.Message, "无法使用此目录"); }
                }
            };
            bool busy = false;
            form.FormClosing += (sender, e) => { e.Cancel = busy; };
            install.Click += async delegate
            {
                if (busy) return;
                string folder;
                try { folder = Destination(path.Text); }
                catch (Exception e) { MessageBox.Show(form, e.Message, "请检查安装位置"); path.Focus(); return; }
                path.Text = folder;
                busy = true;
                path.Enabled = browse.Enabled = reset.Enabled = install.Enabled = cancel.Enabled = false;
                progress.Visible = true;
                install.Text = "正在安装…";
                try { await Task.Run(() => Extract(folder)); }
                catch (Exception e)
                {
                    MessageBox.Show(form, e.Message + "\n请选择其他可写位置后重试。", "安装未完成",
                        MessageBoxButtons.OK, MessageBoxIcon.Error);
                    return;
                }
                finally
                {
                    busy = false;
                    progress.Visible = false;
                    path.Enabled = browse.Enabled = reset.Enabled = install.Enabled = cancel.Enabled = true;
                    install.Text = "开始安装";
                }
                Finish(folder);
                form.Close();
            };
            Application.Run(form);
        }
    }

    private static void Finish(string folder)
    {
        string message = "安装完成，请从开始菜单打开 Potato。\n\n安装位置：" + folder;
        try
        {
            string link = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Programs), "Potato " + WindowsReleaseVersion.Value + ".lnk");
            if (File.Exists(link)) throw new IOException();
            dynamic shell = Activator.CreateInstance(Type.GetTypeFromProgID("WScript.Shell"));
            dynamic shortcut = shell.CreateShortcut(link);
            shortcut.TargetPath = Path.Combine(folder, "Potato.exe");
            shortcut.WorkingDirectory = folder;
            shortcut.Save();
        }
        catch { message = "已安装，未创建快捷方式。请直接打开\n" + Path.Combine(folder, "Potato.exe"); }
        MessageBox.Show(message, "Potato", MessageBoxButtons.OK, MessageBoxIcon.Information);
    }
}
