package pro.sketchware.github;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import pro.sketchware.R;

/**
 * The in-app GitHub manager: sign in (OAuth device flow or PAT), push the
 * entire project source to a repository, pull it back, browse/edit files with
 * commits, and manage branches, issues, pull requests and releases — without
 * ever leaving Sketchware Pro.
 */
public class GitHubActivity extends AppCompatActivity {

    public interface StringCallback {
        void onValue(String value);
    }

    private GitHubAuth auth;
    private String selectedRepo;

    private TextView accountStatus;
    private TextView projectStatus;
    private TextView selectedRepoView;
    private TextView statusView;
    private ProgressBar progress;
    private Button signOut;
    private Button pushButton;
    private Button pullButton;
    private View repoActions;

    private final Handler pollHandler = new Handler(Looper.getMainLooper());
    private Runnable pollRunnable;
    private AlertDialog deviceDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_github);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setTitle("GitHub");

        auth = new GitHubAuth(this);

        accountStatus = findViewById(R.id.account_status);
        projectStatus = findViewById(R.id.project_status);
        selectedRepoView = findViewById(R.id.selected_repo);
        statusView = findViewById(R.id.github_status);
        progress = findViewById(R.id.github_progress);
        signOut = findViewById(R.id.btn_sign_out);
        pushButton = findViewById(R.id.btn_push_project);
        pullButton = findViewById(R.id.btn_pull_project);
        repoActions = findViewById(R.id.repo_actions);

        ((Button) findViewById(R.id.btn_sign_in)).setOnClickListener(v -> signIn());
        findViewById(R.id.btn_own_client_id).setOnClickListener(v ->
                promptString("Your own GitHub OAuth App client ID",
                        "Settings → Developer settings → OAuth Apps → enable Device flow",
                        auth.getOAuthClientId(), new StringCallback() {
                            @Override
                            public void onValue(String value) {
                                if (value.isEmpty()) {
                                    showStatus("Client id unchanged.");
                                    return;
                                }
                                auth.setOAuthClientId(value);
                                showStatus("Using your OAuth App — separate rate limit from the shared one.");
                                startDeviceFlow();
                            }
                        }));
        signOut.setOnClickListener(v -> {
            auth.clear();
            refreshAccount();
            showStatus("Signed out.");
        });
        findViewById(R.id.btn_add_token).setOnClickListener(v -> {
            String token = text(R.id.token_input);
            if (token.isEmpty()) {
                showStatus("Paste a token first.");
                return;
            }
            auth.setToken(token);
            ((EditText) findViewById(R.id.token_input)).setText("");
            verifyUser();
        });

        pushButton.setOnClickListener(v -> pushProject());
        pullButton.setOnClickListener(v -> pullProject());

        findViewById(R.id.btn_refresh_repos).setOnClickListener(v -> loadRepos());
        findViewById(R.id.btn_create_repo).setOnClickListener(v -> createRepo());

        findViewById(R.id.btn_repo_files).setOnClickListener(v -> filesDialog());
        findViewById(R.id.btn_repo_branches).setOnClickListener(v -> branchesDialog());
        findViewById(R.id.btn_repo_issues).setOnClickListener(v -> issuesDialog());
        findViewById(R.id.btn_repo_pulls).setOnClickListener(v -> pullsDialog());
        findViewById(R.id.btn_repo_releases).setOnClickListener(v -> releasesDialog());

        refreshAccount();
        updateProjectStatus();
        if (auth.hasToken()) verifyUser();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pollRunnable != null) pollHandler.removeCallbacks(pollRunnable);
    }

    // ------------------------------------------------------------- helpers

    private String text(int viewId) {
        return ((EditText) findViewById(viewId)).getText().toString().trim();
    }

    private void showStatus(String message) {
        statusView.setText(message == null ? "" : message);
    }

    private void busy(final boolean running) {
        progress.setVisibility(running ? View.VISIBLE : View.GONE);
    }

    /** Run network work on a background thread; deliver errors to the status line. */
    private void runBg(final Runnable work) {
        busy(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    work.run();
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            showStatus("Error: " + (e.getMessage() == null
                                    ? e.getClass().getSimpleName() : e.getMessage()));
                        }
                    });
                } finally {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy(false);
                        }
                    });
                }
            }
        }).start();
    }

    private void promptString(String title, String hint, String initial,
                              final StringCallback callback) {
        final EditText input = new EditText(this);
        input.setHint(hint);
        if (initial != null) input.setText(initial);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(input)
                .setPositiveButton("OK", (d, w) -> callback.onValue(
                        input.getText().toString().trim()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showList(String title, final List<String> rows,
                          final StringCallback onPick) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(rows.toArray(new String[0]),
                        (d, which) -> onPick.onValue(rows.get(which)))
                .setNegativeButton("Close", null)
                .show();
    }

    // ------------------------------------------------------------- account

    private void refreshAccount() {
        boolean signedIn = auth.hasToken();
        accountStatus.setText(signedIn
                ? "Signed in" + (auth.getLogin().isEmpty() ? "" : " as " + auth.getLogin())
                : "Not signed in — sign in with GitHub (device flow) or paste a token");
        signOut.setEnabled(signedIn);
        pushButton.setEnabled(signedIn);
        pullButton.setEnabled(signedIn);
    }

    private void verifyUser() {
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONObject user = new GitHubApi(auth.getToken()).getUser();
                    auth.setLogin(user.optString("login", ""));
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            refreshAccount();
                            showStatus("Signed in as " + auth.getLogin() + ".");
                            loadRepos();
                        }
                    });
                } catch (java.io.IOException e) {
                    throw new RuntimeException(e);
                }
            }
        });
    }

    private void signIn() {
        String clientId = auth.getOAuthClientId();
        if (clientId.isEmpty()) {
            promptString("GitHub OAuth App client ID",
                    "Settings → Developer settings → OAuth Apps → enable Device flow", null,
                    new StringCallback() {
                        @Override
                        public void onValue(String value) {
                            if (value.isEmpty()) {
                                showStatus("A client ID is required for device-flow sign in."
                                        + " You can also paste a Personal Access Token below.");
                                return;
                            }
                            auth.setOAuthClientId(value);
                            startDeviceFlow();
                        }
                    });
        } else {
            startDeviceFlow();
        }
    }

    private void startDeviceFlow() {
        final String clientId = auth.getOAuthClientId();
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONObject code = auth.requestDeviceCode(clientId, GitHubAuth.SCOPE_DEFAULT);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            showDeviceDialog(code);
                        }
                    });
                } catch (java.io.IOException e) {
                    throw new RuntimeException(e);
                }
            }
        });
    }

    private void showDeviceDialog(JSONObject code) {
        View body = LayoutInflater.from(this).inflate(R.layout.dialog_github_device, null);
        TextView urlView = body.findViewById(R.id.device_url);
        TextView codeView = body.findViewById(R.id.device_code);
        final TextView status = body.findViewById(R.id.device_status);
        String url = code.optString("verification_uri", "https://github.com/login/device");
        urlView.setText(url);
        codeView.setText(code.optString("user_code", "????-????"));
        status.setText("Waiting for approval…");

        deviceDialog = new AlertDialog.Builder(this)
                .setTitle("Sign in to GitHub")
                .setView(body)
                .setPositiveButton("I've approved it", (d, w) -> { /* poll reports itself */ })
                .setNegativeButton("Cancel", (d, w) -> {
                    if (pollRunnable != null) pollHandler.removeCallbacks(pollRunnable);
                })
                .create();
        deviceDialog.show();

        final String clientId = auth.getOAuthClientId();
        final String deviceCode = code.optString("device_code", "");
        final long[] intervalMs = {Math.max(5, code.optInt("interval", 5)) * 1000L};
        final int[] attempts = {0};

        pollRunnable = new Runnable() {
            @Override
            public void run() {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final GitHubAuth.PollResult result =
                                auth.pollDeviceToken(clientId, deviceCode);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (deviceDialog == null || !deviceDialog.isShowing()) return;
                                attempts[0]++;
                                if ("ok".equals(result.status)) {
                                    auth.setToken(result.token);
                                    deviceDialog.dismiss();
                                    verifyUser();
                                } else if ("pending".equals(result.status)) {
                                    status.setText("Waiting for approval… (" + attempts[0] + ")");
                                    pollHandler.postDelayed(pollRunnable, intervalMs[0]);
                                } else if ("slow_down".equals(result.status)) {
                                    intervalMs[0] += 5000L;
                                    status.setText("Slowing down polling…");
                                    pollHandler.postDelayed(pollRunnable, intervalMs[0]);
                                } else if ("expired".equals(result.status)) {
                                    status.setText("The code expired — sign in again."
                                            + " If sign-in keeps failing (e.g. shared rate limit),"
                                            + " paste a Personal Access Token instead below.");
                                } else if ("denied".equals(result.status)) {
                                    status.setText("Sign in was denied.");
                                } else {
                                    status.setText("Error: " + result.message
                                            + " — you can paste a Personal Access Token"
                                            + " instead (no OAuth App needed).");
                                }
                            }
                        });
                    }
                }).start();
            }
        };
        pollHandler.postDelayed(pollRunnable, intervalMs[0]);
    }

    // ------------------------------------------------------- project push

    private void updateProjectStatus() {
        String scId = getIntent().getStringExtra("sc_id");
        if (scId == null || scId.isEmpty()) {
            projectStatus.setText("No project is open — push/pull is disabled.");
            pushButton.setEnabled(false);
            pullButton.setEnabled(false);
        } else {
            projectStatus.setText("Project sc_id: " + scId
                    + " — push sends the ENTIRE source (all screens' view/logic/"
                    + "components/events, resources, assets) under sketchware/.");
        }
    }

    private String currentScId() {
        return getIntent().getStringExtra("sc_id");
    }

    private String currentBranch() {
        String branch = text(R.id.branch_input);
        return branch.isEmpty() ? "main" : branch;
    }

    private void pushProject() {
        final String repo = text(R.id.repo_input);
        if (repo.isEmpty()) {
            showStatus("Enter a repository as owner/name first.");
            return;
        }
        final String scId = currentScId();
        final String branch = currentBranch();
        final String message = text(R.id.message_input);
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final ProjectPackager.PushResult result =
                            ProjectPackager.pushProject(new GitHubApi(auth.getToken()),
                                    repo, branch, scId, message);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            showStatus("Pushed to " + repo + ":" + branch + " — "
                                    + result.summary());
                        }
                    });
                } catch (Exception e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }
        });
    }

    private void pullProject() {
        final String repo = text(R.id.repo_input);
        if (repo.isEmpty()) {
            showStatus("Enter a repository as owner/name first.");
            return;
        }
        final String scId = currentScId();
        final String branch = currentBranch();
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final int restored = ProjectPackager.pullProject(
                            new GitHubApi(auth.getToken()), repo, branch, scId);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            showStatus("Pulled " + restored + " files from "
                                    + repo + ":" + branch + " into the project.");
                        }
                    });
                } catch (Exception e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }
        });
    }

    // -------------------------------------------------------------- repos

    private void loadRepos() {
        if (!auth.hasToken()) {
            showStatus("Sign in first.");
            return;
        }
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONArray repos = new GitHubApi(auth.getToken()).listRepos(1, 100);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            final List<String[]> rows = new ArrayList<String[]>();
                            for (int i = 0; i < repos.length(); i++) {
                                JSONObject repo = repos.optJSONObject(i);
                                if (repo == null) continue;
                                rows.add(new String[]{
                                        repo.optString("full_name", "?"),
                                        (repo.optBoolean("private") ? "private" : "public")
                                                + " · " + repo.optString("updated_at", "")});
                            }
                            ListView list = findViewById(R.id.repo_list);
                            list.setAdapter(new TwoLineAdapter(rows));
                            list.setOnItemClickListener((parent, view, position, id) -> {
                                selectedRepo = rows.get(position)[0];
                                selectedRepoView.setText("Managing: " + selectedRepo
                                        + " (branch: " + currentBranch() + ")");
                                repoActions.setVisibility(View.VISIBLE);
                                ((EditText) findViewById(R.id.repo_input)).setText(selectedRepo);
                            });
                            showStatus("Loaded " + rows.size() + " repositories.");
                        }
                    });
                } catch (Exception e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }
        });
    }

    private void createRepo() {
        promptString("New repository", "name", null, new StringCallback() {
            @Override
            public void onValue(final String name) {
                if (name.isEmpty()) return;
                runBg(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            JSONObject repo = new GitHubApi(auth.getToken())
                                    .createRepo(name, true, "Created from Sketchware Pro", true);
                            final String fullName = repo.optString("full_name", name);
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    ((EditText) findViewById(R.id.repo_input)).setText(fullName);
                                    showStatus("Created " + fullName + " (private).");
                                    loadRepos();
                                }
                            });
                        } catch (Exception e) {
                            throw new RuntimeException(e.getMessage(), e);
                        }
                    }
                });
            }
        });
    }

    // -------------------------------------------------------------- files

    private void filesDialog() {
        if (selectedRepo == null) return;
        final String branch = currentBranch();
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONArray tree = new GitHubApi(auth.getToken())
                            .listTree(selectedRepo, branch);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            final List<String> paths = new ArrayList<String>();
                            for (int i = 0; i < tree.length(); i++) {
                                JSONObject item = tree.optJSONObject(i);
                                if (item == null
                                        || !"blob".equals(item.optString("type"))) continue;
                                paths.add(item.optString("path", ""));
                            }
                            showList(selectedRepo + " · files", paths, new StringCallback() {
                                @Override
                                public void onValue(String path) {
                                    openFileEditor(path, branch);
                                }
                            });
                        }
                    });
                } catch (Exception e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }
        });
    }

    private void openFileEditor(final String path, final String branch) {
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    GitHubApi api = new GitHubApi(auth.getToken());
                    String sha = null;
                    try {
                        JSONObject file = api.getFile(selectedRepo, path, branch);
                        sha = file.optString("sha", null);
                    } catch (GitHubApi.GitHubException e) {
                        // Only a missing file (404) means "new file" — surface
                        // every other API failure (403, 5xx) to the user.
                        if (e.status != 404) throw e;
                    }
                    final byte[] content = api.getFileRaw(selectedRepo, path, branch);
                    final String body = new String(content, StandardCharsets.UTF_8);
                    final String fileSha = sha;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            final EditText editor = new EditText(GitHubActivity.this);
                            editor.setMinLines(10);
                            editor.setGravity(android.view.Gravity.TOP);
                            editor.setTextSize(12);
                            editor.setTypeface(android.graphics.Typeface.MONOSPACE);
                            editor.setText(body);
                            new AlertDialog.Builder(GitHubActivity.this)
                                    .setTitle(path)
                                    .setView(editor)
                                    .setPositiveButton("Commit…", (d, w) -> {
                                        promptString("Commit message",
                                                "Update " + path, "Update " + path,
                                                new StringCallback() {
                                                    @Override
                                                    public void onValue(String message) {
                                                        commitFile(path, branch, fileSha,
                                                                editor.getText().toString(),
                                                                message);
                                                    }
                                                });
                                    })
                                    .setNegativeButton("Close", null)
                                    .show();
                        }
                    });
                } catch (Exception e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }
        });
    }

    private void commitFile(final String path, final String branch, final String sha,
                            final String content, final String message) {
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    new GitHubApi(auth.getToken()).putFile(selectedRepo, path,
                            content.getBytes(StandardCharsets.UTF_8), message, branch, sha);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            showStatus("Committed " + path + " to " + branch + ".");
                        }
                    });
                } catch (Exception e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }
        });
    }

    // ------------------------------------------------------------ branches

    private void branchesDialog() {
        if (selectedRepo == null) return;
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONArray branches = new GitHubApi(auth.getToken())
                            .listBranches(selectedRepo);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            final List<String> names = new ArrayList<String>();
                            for (int i = 0; i < branches.length(); i++) {
                                JSONObject b = branches.optJSONObject(i);
                                if (b != null) names.add(b.optString("name", ""));
                            }
                            new AlertDialog.Builder(GitHubActivity.this)
                                    .setTitle(selectedRepo + " · branches")
                                    .setItems(names.toArray(new String[0]), (d, which) -> {
                                        ((EditText) findViewById(R.id.branch_input))
                                                .setText(names.get(which));
                                        showStatus("Working branch set to "
                                                + names.get(which) + ".");
                                    })
                                    .setPositiveButton("New branch", (d, w) ->
                                            promptString("New branch", "name", null,
                                                    new StringCallback() {
                                                        @Override
                                                        public void onValue(final String name) {
                                                            if (name.isEmpty()) return;
                                                            runBg(new Runnable() {
                                                                @Override
                                                                public void run() {
                                                                    try {
                                                                        GitHubApi api =
                                                                                new GitHubApi(auth.getToken());
                                                                        String head = api.branchHeadSha(
                                                                                selectedRepo, currentBranch());
                                                                        if (head == null) {
                                                                            throw new java.io.IOException(
                                                                                    "Base branch has no commits yet — push the project first.");
                                                                        }
                                                                        api.createBranch(selectedRepo, head, name);
                                                                        runOnUiThread(new Runnable() {
                                                                            @Override
                                                                            public void run() {
                                                                                showStatus("Created branch " + name + ".");
                                                                            }
                                                                        });
                                                                    } catch (Exception e) {
                                                                        throw new RuntimeException(e.getMessage(), e);
                                                                    }
                                                                }
                                                            });
                                                        }
                                                    }))
                                    .setNegativeButton("Close", null)
                                    .show();
                        }
                    });
                } catch (Exception e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }
        });
    }

    // -------------------------------------------------------------- issues

    private void issuesDialog() {
        if (selectedRepo == null) return;
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONArray issues = new GitHubApi(auth.getToken())
                            .listIssues(selectedRepo, "open");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            final List<String> rows = new ArrayList<String>();
                            final List<Integer> numbers = new ArrayList<Integer>();
                            for (int i = 0; i < issues.length(); i++) {
                                JSONObject issue = issues.optJSONObject(i);
                                if (issue == null || issue.has("pull_request")) continue;
                                numbers.add(issue.optInt("number", 0));
                                rows.add("#" + issue.optInt("number", 0) + " "
                                        + issue.optString("title", ""));
                            }
                            new AlertDialog.Builder(GitHubActivity.this)
                                    .setTitle(selectedRepo + " · open issues")
                                    .setItems(rows.toArray(new String[0]), (d, which) -> {
                                        final int number = numbers.get(which);
                                        promptString("Comment on #" + number,
                                                "comment", null, new StringCallback() {
                                                    @Override
                                                    public void onValue(final String body) {
                                                        if (body.isEmpty()) return;
                                                        runBg(new Runnable() {
                                                            @Override
                                                            public void run() {
                                                                try {
                                                                    new GitHubApi(auth.getToken())
                                                                            .commentIssue(selectedRepo,
                                                                                    number, body);
                                                                    runOnUiThread(new Runnable() {
                                                                        @Override
                                                                        public void run() {
                                                                            showStatus("Commented on #" + number + ".");
                                                                        }
                                                                    });
                                                                } catch (Exception e) {
                                                                    throw new RuntimeException(e.getMessage(), e);
                                                                }
                                                            }
                                                        });
                                                    }
                                                });
                                    })
                                    .setPositiveButton("New issue", (d, w) ->
                                            promptString("New issue", "title", null,
                                                    new StringCallback() {
                                                        @Override
                                                        public void onValue(final String title) {
                                                            if (title.isEmpty()) return;
                                                            runBg(new Runnable() {
                                                                @Override
                                                                public void run() {
                                                                    try {
                                                                        JSONObject created =
                                                                                new GitHubApi(auth.getToken())
                                                                                        .createIssue(selectedRepo,
                                                                                                title, "");
                                                                        runOnUiThread(new Runnable() {
                                                                            @Override
                                                                            public void run() {
                                                                                showStatus("Created issue #"
                                                                                        + created.optInt("number", 0) + ".");
                                                                            }
                                                                        });
                                                                    } catch (Exception e) {
                                                                        throw new RuntimeException(e.getMessage(), e);
                                                                    }
                                                                }
                                                            });
                                                        }
                                                    }))
                                    .setNegativeButton("Close", null)
                                    .show();
                        }
                    });
                } catch (Exception e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }
        });
    }

    // ---------------------------------------------------------- pull reqs

    private void pullsDialog() {
        if (selectedRepo == null) return;
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONArray pulls = new GitHubApi(auth.getToken())
                            .listPulls(selectedRepo, "open");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            final List<String> rows = new ArrayList<String>();
                            final List<Integer> numbers = new ArrayList<Integer>();
                            for (int i = 0; i < pulls.length(); i++) {
                                JSONObject pull = pulls.optJSONObject(i);
                                if (pull == null) continue;
                                numbers.add(pull.optInt("number", 0));
                                rows.add("#" + pull.optInt("number", 0) + " "
                                        + pull.optString("title", ""));
                            }
                            new AlertDialog.Builder(GitHubActivity.this)
                                    .setTitle(selectedRepo + " · open pull requests")
                                    .setItems(rows.toArray(new String[0]), (d, which) -> {
                                        final int number = numbers.get(which);
                                        new AlertDialog.Builder(GitHubActivity.this)
                                                .setTitle("Merge PR #" + number + "?")
                                                .setPositiveButton("Merge", (d2, w2) ->
                                                        runBg(new Runnable() {
                                                            @Override
                                                            public void run() {
                                                                try {
                                                                    boolean merged =
                                                                            new GitHubApi(auth.getToken())
                                                                                    .mergePull(selectedRepo, number, null);
                                                                    runOnUiThread(new Runnable() {
                                                                        @Override
                                                                        public void run() {
                                                                            showStatus(merged
                                                                                    ? "Merged #" + number + "."
                                                                                    : "Merge of #" + number + " did not complete.");
                                                                        }
                                                                    });
                                                                } catch (Exception e) {
                                                                    throw new RuntimeException(e.getMessage(), e);
                                                                }
                                                            }
                                                        }))
                                                .setNegativeButton("Cancel", null)
                                                .show();
                                    })
                                    .setPositiveButton("New PR", (d, w) ->
                                            promptString("New pull request", "title", null,
                                                    new StringCallback() {
                                                        @Override
                                                        public void onValue(final String title) {
                                                            if (title.isEmpty()) return;
                                                            promptString("PR source branch",
                                                                    "head (e.g. feature-x)",
                                                                    currentBranch(),
                                                                    new StringCallback() {
                                                                @Override
                                                                public void onValue(final String head) {
                                                                    promptString("PR target branch",
                                                                            "base", "main",
                                                                            new StringCallback() {
                                                                                @Override
                                                                                public void onValue(final String base) {
                                                                                    runBg(new Runnable() {
                                                                                        @Override
                                                                                        public void run() {
                                                                                            try {
                                                                                                JSONObject created =
                                                                                                        new GitHubApi(auth.getToken())
                                                                                                                .createPull(selectedRepo,
                                                                                                                        title, "", head, base);
                                                                                                runOnUiThread(new Runnable() {
                                                                                                    @Override
                                                                                                    public void run() {
                                                                                                        showStatus("Created PR #"
                                                                                                                + created.optInt("number", 0) + ".");
                                                                                                    }
                                                                                                });
                                                                                            } catch (Exception e) {
                                                                                                throw new RuntimeException(e.getMessage(), e);
                                                                                            }
                                                                                        }
                                                                                    });
                                                                                }
                                                                            });
                                                                }
                                                            });
                                                        }
                                                    }))
                                    .setNegativeButton("Close", null)
                                    .show();
                        }
                    });
                } catch (Exception e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }
        });
    }

    // ------------------------------------------------------------ releases

    private void releasesDialog() {
        if (selectedRepo == null) return;
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONArray releases = new GitHubApi(auth.getToken())
                            .listReleases(selectedRepo);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            final List<String> rows = new ArrayList<String>();
                            for (int i = 0; i < releases.length(); i++) {
                                JSONObject release = releases.optJSONObject(i);
                                if (release == null) continue;
                                rows.add(release.optString("tag_name", "?") + " — "
                                        + release.optString("name", ""));
                            }
                            new AlertDialog.Builder(GitHubActivity.this)
                                    .setTitle(selectedRepo + " · releases")
                                    .setItems(rows.toArray(new String[0]), null)
                                    .setPositiveButton("New release", (d, w) ->
                                            promptString("Release tag", "e.g. v1.0.0", null,
                                                    new StringCallback() {
                                                        @Override
                                                        public void onValue(final String tag) {
                                                            if (tag.isEmpty()) return;
                                                            promptString("Release title",
                                                                    "name", tag,
                                                                    new StringCallback() {
                                                                @Override
                                                                public void onValue(final String name) {
                                                                    runBg(new Runnable() {
                                                                        @Override
                                                                        public void run() {
                                                                            try {
                                                                                JSONObject created =
                                                                                        new GitHubApi(auth.getToken())
                                                                                                .createRelease(selectedRepo,
                                                                                                        tag, name, "", false, false);
                                                                                runOnUiThread(new Runnable() {
                                                                                    @Override
                                                                                    public void run() {
                                                                                        showStatus("Published release "
                                                                                                + created.optString("tag_name", tag) + ".");
                                                                                    }
                                                                                });
                                                                            } catch (Exception e) {
                                                                                throw new RuntimeException(e.getMessage(), e);
                                                                            }
                                                                        }
                                                                    });
                                                                }
                                                            });
                                                        }
                                                    }))
                                    .setNegativeButton("Close", null)
                                    .show();
                        }
                    });
                } catch (Exception e) {
                    throw new RuntimeException(e.getMessage(), e);
                }
            }
        });
    }

    // -------------------------------------------------------- list adapter

    private static class TwoLineAdapter extends BaseAdapter {
        private final List<String[]> rows;

        TwoLineAdapter(List<String[]> rows) {
            this.rows = rows;
        }

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (convertView == null) {
                convertView = LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.row_simple, parent, false);
            }
            ((TextView) convertView.findViewById(R.id.row_title))
                    .setText(rows.get(position)[0]);
            ((TextView) convertView.findViewById(R.id.row_subtitle))
                    .setText(rows.get(position)[1]);
            return convertView;
        }
    }
}
