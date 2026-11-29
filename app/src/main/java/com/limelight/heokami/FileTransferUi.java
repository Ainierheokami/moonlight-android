package com.limelight.heokami;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.net.Uri;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.text.format.Formatter;

import androidx.documentfile.provider.DocumentFile;

import com.limelight.Game;
import com.limelight.R;
import com.limelight.nvstream.filetransfer.FileEntry;
import com.limelight.nvstream.filetransfer.FileOffer;
import com.limelight.nvstream.filetransfer.FileTransferManager;
import com.limelight.utils.AppToast;
import com.limelight.utils.OverlayAlertDialog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The stream's file copy UI (see {@link FileTransferManager}): a toast when the host copies files, the game
 * menu's "save the host's files" (into a folder picked once and remembered) and "send files to the host"
 * (files or a folder from the system picker), and throttled progress toasts. The pickers cover the stream
 * without ending it: Game only disconnects when it finishes.
 */
public final class FileTransferUi implements FileTransferManager.Listener {
    public static final int REQUEST_SAVE_FOLDER = 0x5F01;
    public static final int REQUEST_SEND_FILES = 0x5F02;
    public static final int REQUEST_SEND_FOLDER = 0x5F03;

    private static final String PREF_SAVE_TREE = "file_transfer_save_tree";
    private static final long PROGRESS_INTERVAL_MS = 2500;

    private final Game game;
    private FileTransferManager manager;
    private long lastSaveToast;
    private long lastSendToast;
    private boolean sendDoneShown;
    // A picker result that came back while the stream was reconnecting (background playback off: opening the
    // picker suspended the stream). Files picked to send are offered once the stream is back.
    private List<Uri> pendingFiles;
    private List<Uri> pendingFolders;

    public FileTransferUi(Game game) {
        this.game = game;
    }

    public void attach(FileTransferManager manager) {
        this.manager = manager;
        if (manager != null && (pendingFiles != null || pendingFolders != null)) {
            List<Uri> files = pendingFiles != null ? pendingFiles : Collections.<Uri>emptyList();
            List<Uri> folders = pendingFolders != null ? pendingFolders : Collections.<Uri>emptyList();
            pendingFiles = null;
            pendingFolders = null;
            sendDoneShown = false;
            manager.offer(files, folders);
        }
    }

    public FileTransferManager getManager() {
        return manager;
    }

    // ---- Menu entries ----

    /** "Save the host's files": where to, or the progress of a save that is running. */
    public void showReceiveDialog() {
        if (manager == null) {
            toast(game.getString(R.string.file_transfer_unavailable), true);
            return;
        }
        if (manager.isSaving()) {
            new OverlayAlertDialog.Builder(game)
                    .setTitle(R.string.file_transfer_receive_title)
                    .setMessage(R.string.file_transfer_saving_running)
                    .setPositiveButton(R.string.file_transfer_cancel_transfer, (d, w) -> manager.cancel())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }
        final FileOffer offer = manager.getHostOffer();
        if (offer == null || offer.getExpiresAtMs() <= System.currentTimeMillis()) {
            toast(game.getString(R.string.file_transfer_no_host_files), true);
            return;
        }
        final Uri tree = savedTree();
        OverlayAlertDialog.Builder builder = new OverlayAlertDialog.Builder(game)
                .setTitle(R.string.file_transfer_receive_title)
                .setMessage(describe(offer));
        if (tree != null) {
            builder.setPositiveButton(game.getString(R.string.file_transfer_save_to, folderName(tree)),
                    (d, w) -> startSave(tree));
            builder.setNeutralButton(R.string.file_transfer_choose_folder, (d, w) -> pickSaveFolder());
        } else {
            builder.setPositiveButton(R.string.file_transfer_choose_folder_and_save, (d, w) -> pickSaveFolder());
        }
        builder.setNegativeButton(android.R.string.cancel, null).show();
    }

    /** "Send files to the host": files, or a whole folder. */
    public void showSendDialog() {
        if (manager == null) {
            toast(game.getString(R.string.file_transfer_unavailable), true);
            return;
        }
        CharSequence[] items = {
                game.getString(R.string.file_transfer_pick_files),
                game.getString(R.string.file_transfer_pick_folder),
        };
        new OverlayAlertDialog.Builder(game)
                .setTitle(R.string.file_transfer_send_title)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                .addCategory(Intent.CATEGORY_OPENABLE)
                                .setType("*/*")
                                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        launch(intent, REQUEST_SEND_FILES);
                    } else {
                        launch(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_SEND_FOLDER);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Game forwards its activity results here; true when it was one of ours. */
    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_SAVE_FOLDER && requestCode != REQUEST_SEND_FILES
                && requestCode != REQUEST_SEND_FOLDER) {
            return false;
        }
        if (resultCode != Activity.RESULT_OK || data == null) {
            return true;
        }
        if (manager == null && requestCode == REQUEST_SAVE_FOLDER) {
            // The stream reconnected while the picker was open: the host's list went with the old connection.
            toast(game.getString(R.string.file_transfer_copy_again), true);
            return true;
        }
        if (requestCode == REQUEST_SAVE_FOLDER) {
            Uri tree = data.getData();
            if (tree == null) {
                return true;
            }
            try {
                game.getContentResolver().takePersistableUriPermission(tree,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // Still usable for this save.
            }
            prefs().edit().putString(PREF_SAVE_TREE, tree.toString()).apply();
            startSave(tree);
        } else if (requestCode == REQUEST_SEND_FILES) {
            List<Uri> uris = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    if (clip.getItemAt(i).getUri() != null) {
                        uris.add(clip.getItemAt(i).getUri());
                    }
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (manager == null) {
                pendingFiles = uris;
                return true;
            }
            sendDoneShown = false;
            manager.offer(uris, Collections.<Uri>emptyList());
        } else {
            Uri tree = data.getData();
            if (tree != null && manager == null) {
                pendingFolders = Collections.singletonList(tree);
            } else if (tree != null) {
                sendDoneShown = false;
                manager.offer(Collections.<Uri>emptyList(), Collections.singletonList(tree));
            }
        }
        return true;
    }

    // ---- FileTransferManager.Listener (worker threads) ----

    @Override
    public void onHostOffer(FileOffer offer) {
        toast(game.getString(R.string.file_transfer_host_copied, describeShort(offer)), true);
    }

    @Override
    public void onSaveProgress(long loaded, long total, int filesDone, int fileCount) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastSaveToast < PROGRESS_INTERVAL_MS || total <= 0) {
            return;
        }
        lastSaveToast = now;
        toast(game.getString(R.string.file_transfer_saving_progress, filesDone, fileCount,
                (int) (loaded * 100 / total)), false);
    }

    @Override
    public void onSaveFinished(int files, Throwable error, boolean cancelled) {
        lastSaveToast = 0;
        if (cancelled) {
            toast(game.getString(R.string.file_transfer_save_cancelled), false);
        } else if (error != null) {
            toast(game.getString(R.string.file_transfer_save_failed, message(error)), true);
        } else {
            toast(game.getString(R.string.file_transfer_saved, files), true);
        }
    }

    @Override
    public void onOfferSent(int fileCount, long totalSize) {
        toast(game.getString(R.string.file_transfer_sent, fileCount, Formatter.formatShortFileSize(game, totalSize)), true);
    }

    @Override
    public void onOfferFailed(Throwable error) {
        toast(game.getString(R.string.file_transfer_send_failed, message(error)), true);
    }

    @Override
    public void onSendProgress(long loaded, long total) {
        if (loaded >= total) {
            if (!sendDoneShown) {
                sendDoneShown = true;
                toast(game.getString(R.string.file_transfer_host_pasted), false);
            }
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastSendToast < PROGRESS_INTERVAL_MS) {
            return;
        }
        lastSendToast = now;
        toast(game.getString(R.string.file_transfer_host_pasting, (int) (loaded * 100 / total)), false);
    }

    // ---- helpers ----

    private void startSave(Uri tree) {
        if (manager == null) {
            return;
        }
        lastSaveToast = 0;
        if (manager.save(tree)) {
            toast(game.getString(R.string.file_transfer_saving_to, folderName(tree)), false);
        } else {
            toast(game.getString(R.string.file_transfer_no_host_files), true);
        }
    }

    private void pickSaveFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        launch(intent, REQUEST_SAVE_FOLDER);
    }

    private void launch(Intent intent, int requestCode) {
        try {
            game.startActivityForResult(intent, requestCode);
        } catch (Exception e) {
            toast(game.getString(R.string.file_transfer_picker_missing), true);
        }
    }

    /** The remembered save folder, while this app may still write to it. */
    private Uri savedTree() {
        String saved = prefs().getString(PREF_SAVE_TREE, null);
        if (saved == null) {
            return null;
        }
        Uri tree = Uri.parse(saved);
        for (UriPermission permission : game.getContentResolver().getPersistedUriPermissions()) {
            if (permission.getUri().equals(tree) && permission.isWritePermission()) {
                return tree;
            }
        }
        return null;
    }

    private String folderName(Uri tree) {
        DocumentFile folder = DocumentFile.fromTreeUri(game, tree);
        String name = folder != null ? folder.getName() : null;
        return name != null ? name : tree.getLastPathSegment();
    }

    private String describeShort(FileOffer offer) {
        return game.getString(R.string.file_transfer_summary, offer.getFileCount(),
                Formatter.formatShortFileSize(game, offer.getTotalSize()));
    }

    private String describe(FileOffer offer) {
        StringBuilder text = new StringBuilder(describeShort(offer));
        int shown = 0;
        for (FileEntry entry : offer.getEntries()) {
            if (entry.getPath().indexOf('/') >= 0) {
                continue; // top-level names only
            }
            if (shown == 5) {
                text.append("\n…");
                break;
            }
            text.append("\n• ").append(entry.getPath()).append(entry.getDir() ? "/" : "");
            shown++;
        }
        return text.toString();
    }

    private static String message(Throwable error) {
        String message = error.getMessage();
        return message != null && !message.isEmpty() ? message : error.getClass().getSimpleName();
    }

    private SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(game);
    }

    private void toast(String text, boolean longer) {
        game.runOnUiThread(() -> {
            if (!game.isFinishing()) {
                AppToast.makeText(game, text, longer ? AppToast.LENGTH_LONG : AppToast.LENGTH_SHORT).show();
            }
        });
    }
}
