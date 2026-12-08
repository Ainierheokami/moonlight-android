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
import com.limelight.nvstream.filetransfer.HostFileSaver;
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
    public static final int REQUEST_SEND_IMAGE = 0x5F04;

    private static final String PREF_SAVE_TREE = "file_transfer_save_tree";
    private static final String PREF_LAST_SEND_FILE = "file_transfer_last_send_file";
    private static final String PREF_LAST_SEND_TREE = "file_transfer_last_send_tree";
    // The host stopped asking for chunks this long ago: its paste ended or was given up.
    private static final long PASTE_IDLE_MS = 15000;

    private final Game game;
    private final FileTransferProgressCard card;
    private FileTransferManager manager;
    private volatile boolean sendCardShown;
    private volatile boolean sendDoneShown;
    private volatile String saveFolderName;
    private final Runnable pasteIdle = () -> {
        sendCardShown = false;
        hideCard();
    };
    // A picker result that came back while the stream was reconnecting (background playback off: opening the
    // picker suspended the stream). Files picked to send are offered once the stream is back.
    private List<Uri> pendingFiles;
    private List<Uri> pendingFolders;
    private Uri pendingImage;

    public FileTransferUi(Game game) {
        this.game = game;
        this.card = new FileTransferProgressCard(game, () -> {
            if (manager != null) {
                manager.cancel();
            }
        });
    }

    private void hideCard() {
        card.hide();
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
        if (manager != null && pendingImage != null) {
            Uri image = pendingImage;
            pendingImage = null;
            manager.sendImage(image);
        }
    }

    public FileTransferManager getManager() {
        return manager;
    }

    // ---- Menu entries ----

    /** "Save the host's files": where to, or the progress of a save that is running. */
    public void showReceiveDialog() {
        if (manager == null && game.isTouchTestMode()) {
            playDemo(FileTransferProgressCard.Direction.RECEIVE);
            return;
        }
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

    /** "Send files to the host": an image to paste as a picture, files, or a whole folder. */
    public void showSendDialog() {
        if (manager == null && game.isTouchTestMode()) {
            playDemo(FileTransferProgressCard.Direction.SEND);
            return;
        }
        if (manager == null) {
            toast(game.getString(R.string.file_transfer_unavailable), true);
            return;
        }
        CharSequence[] items = {
                game.getString(R.string.file_transfer_pick_image),
                game.getString(R.string.file_transfer_pick_files),
                game.getString(R.string.file_transfer_pick_folder),
        };
        new OverlayAlertDialog.Builder(game)
                .setTitle(R.string.file_transfer_send_title)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        // An image goes on the host's clipboard as a picture: chats and editors paste it
                        // inline, where a file list would paste as an attachment or not at all.
                        // The photo picker (a grid of the gallery) where the system has it.
                        launch(photoPickerAvailable()
                                ? new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("image/*")
                                : new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                        .addCategory(Intent.CATEGORY_OPENABLE)
                                        .setType("image/*"), REQUEST_SEND_IMAGE);
                    } else if (which == 1) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                .addCategory(Intent.CATEGORY_OPENABLE)
                                .setType("*/*")
                                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        startAt(intent, PREF_LAST_SEND_FILE);
                        launch(intent, REQUEST_SEND_FILES);
                    } else {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                        startAt(intent, PREF_LAST_SEND_TREE);
                        launch(intent, REQUEST_SEND_FOLDER);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Game forwards its activity results here; true when it was one of ours. */
    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_SAVE_FOLDER && requestCode != REQUEST_SEND_FILES
                && requestCode != REQUEST_SEND_FOLDER && requestCode != REQUEST_SEND_IMAGE) {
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
        } else if (requestCode == REQUEST_SEND_IMAGE) {
            Uri image = data.getData();
            if (image == null) {
                return true;
            }
            if (manager == null) {
                pendingImage = image;
                return true;
            }
            manager.sendImage(image);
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
            if (!uris.isEmpty()) {
                prefs().edit().putString(PREF_LAST_SEND_FILE, uris.get(0).toString()).apply();
            }
            if (manager == null) {
                pendingFiles = uris;
                return true;
            }
            sendDoneShown = false;
            manager.offer(uris, Collections.<Uri>emptyList());
        } else {
            Uri tree = data.getData();
            if (tree != null) {
                prefs().edit().putString(PREF_LAST_SEND_TREE, tree.toString()).apply();
            }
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
    public void onSaveProgress(long loaded, long total, int filesDone, int fileCount, String current) {
        card.update(loaded, total, filesDone, fileCount, current);
    }

    @Override
    public void onSaveFinished(HostFileSaver.SaveResult result, Throwable error, boolean cancelled) {
        if (cancelled) {
            card.finish(false, game.getString(R.string.file_transfer_save_cancelled), null);
        } else if (error != null || result == null) {
            card.finish(false, game.getString(R.string.file_transfer_card_save_failed),
                    error != null ? message(error) : null);
        } else {
            card.finish(true, game.getString(R.string.file_transfer_saved, result.getFiles().size()),
                    saveFolderName != null ? game.getString(R.string.file_transfer_card_saved_in, saveFolderName) : null,
                    savedActions(result));
        }
    }

    /**
     * What to do with what was just saved: one file opens or is shared; several are shared together, or
     * their folder opened.
     */
    private List<FileTransferProgressCard.Action> savedActions(HostFileSaver.SaveResult result) {
        List<FileTransferProgressCard.Action> actions = new ArrayList<>();
        final List<HostFileSaver.SavedFile> files = result.getFiles();
        if (files.size() == 1 && result.getTopFolders().isEmpty()) {
            actions.add(new FileTransferProgressCard.Action(game.getString(R.string.file_transfer_open), true,
                    () -> ReceivedFiles.open(game, files.get(0))));
            actions.add(new FileTransferProgressCard.Action(game.getString(R.string.file_transfer_share), false,
                    () -> ReceivedFiles.share(game, files)));
        } else {
            actions.add(new FileTransferProgressCard.Action(game.getString(R.string.file_transfer_open_folder), true,
                    () -> ReceivedFiles.openFolder(game, result.getTree())));
            if (!files.isEmpty()) {
                actions.add(new FileTransferProgressCard.Action(
                        game.getString(files.size() == 1 ? R.string.file_transfer_share : R.string.file_transfer_share_all), false,
                        () -> ReceivedFiles.share(game, files)));
            }
        }
        return actions;
    }

    @Override
    public void onImageSent() {
        toast(game.getString(R.string.file_transfer_image_sent), false);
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
    public void onSendProgress(long loaded, long total, String current) {
        game.runOnUiThread(() -> {
            game.getWindow().getDecorView().removeCallbacks(pasteIdle);
            if (loaded >= total) {
                if (!sendDoneShown) {
                    sendDoneShown = true;
                    sendCardShown = false;
                    card.finish(true, game.getString(R.string.file_transfer_host_pasted),
                            Formatter.formatShortFileSize(game, total));
                }
                return;
            }
            if (!sendCardShown) {
                sendCardShown = true;
                card.start(FileTransferProgressCard.Direction.SEND, total);
            }
            card.update(loaded, total, -1, -1, current);
            game.getWindow().getDecorView().postDelayed(pasteIdle, PASTE_IDLE_MS);
        });
    }

    /**
     * Touch test (no host): plays a made-up transfer in the progress capsule, so its look can be checked
     * without a stream. Nothing is read or written.
     */
    private void playDemo(FileTransferProgressCard.Direction direction) {
        final String[] names = {"Screenshots/2026-11-30 01.47.58.png", "Recordings/Highlights.mp4", "Notes.txt"};
        final long[] sizes = {3_400_000L, 96_000_000L, 12_000L};
        final long total = sizes[0] + sizes[1] + sizes[2];
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        card.start(direction, total);
        final long started = SystemClock.elapsedRealtime();
        handler.post(new Runnable() {
            @Override
            public void run() {
                // About 18 MB/s with some wobble, for 6 seconds.
                long elapsed = SystemClock.elapsedRealtime() - started;
                long loaded = Math.min(total, (long) (elapsed * 16_500L * (1 + 0.15 * Math.sin(elapsed / 400.0))));
                int index = 0;
                long before = 0;
                while (index < sizes.length - 1 && loaded >= before + sizes[index]) {
                    before += sizes[index];
                    index++;
                }
                if (loaded >= total) {
                    List<FileTransferProgressCard.Action> actions = new ArrayList<>();
                    if (direction == FileTransferProgressCard.Direction.RECEIVE) {
                        // The buttons a real save gets, here only to see them: nothing was written.
                        Runnable demo = () -> toast(game.getString(R.string.file_transfer_demo_action), false);
                        actions.add(new FileTransferProgressCard.Action(game.getString(R.string.file_transfer_open_folder), true, demo));
                        actions.add(new FileTransferProgressCard.Action(game.getString(R.string.file_transfer_share_all), false, demo));
                    }
                    card.finish(true, direction == FileTransferProgressCard.Direction.RECEIVE
                                    ? game.getString(R.string.file_transfer_saved, names.length)
                                    : game.getString(R.string.file_transfer_host_pasted),
                            Formatter.formatShortFileSize(game, total), actions);
                    return;
                }
                card.update(loaded, total, direction == FileTransferProgressCard.Direction.RECEIVE ? index : -1,
                        direction == FileTransferProgressCard.Direction.RECEIVE ? names.length : -1, names[index]);
                handler.postDelayed(this, 100);
            }
        });
    }

    // ---- helpers ----

    private void startSave(Uri tree) {
        if (manager == null) {
            return;
        }
        FileOffer offer = manager.getHostOffer();
        if (offer == null) {
            toast(game.getString(R.string.file_transfer_no_host_files), true);
            return;
        }
        saveFolderName = folderName(tree);
        // Shown before the save starts, so its first progress isn't reset by start().
        card.start(FileTransferProgressCard.Direction.RECEIVE, offer.getTotalSize());
        if (!manager.save(tree)) {
            card.hide();
            toast(game.getString(R.string.file_transfer_no_host_files), true);
        }
    }

    private void pickSaveFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startAt(intent, PREF_SAVE_TREE);
        launch(intent, REQUEST_SAVE_FOLDER);
    }

    /** True when the system photo picker is there (Android 13, or 11-12 with its update). */
    private static boolean photoPickerAvailable() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            return true;
        }
        return android.os.Build.VERSION.SDK_INT >= 30
                && android.os.ext.SdkExtensions.getExtensionVersion(android.os.Build.VERSION_CODES.R) >= 2;
    }

    /**
     * Opens the picker where the last pick was made (a file's folder, or the folder itself)
     * instead of "Recent"; the picker ignores a place it can no longer open.
     */
    private void startAt(Intent intent, String pref) {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            return;
        }
        String saved = prefs().getString(pref, null);
        if (saved == null) {
            return;
        }
        Uri uri = Uri.parse(saved);
        try {
            if (android.provider.DocumentsContract.isTreeUri(uri)) {
                uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(uri,
                        android.provider.DocumentsContract.getTreeDocumentId(uri));
            }
            intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, uri);
        } catch (Exception ignored) {
            // Not a document URI: start where the picker likes.
        }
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
