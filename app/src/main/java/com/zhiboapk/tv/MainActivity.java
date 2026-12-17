package com.zhiboapk.tv;

import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime;
import androidx.media3.exoplayer.dash.DashMediaSource;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileWriter;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

@UnstableApi
public class MainActivity extends AppCompatActivity {
    private static final String TAG = "zhibo";
    private static final String PREFS = "zhibo_prefs";
    private static final String PREFS_SOURCE_COOLDOWNS = "source_cooldowns";
    private static final String PREFS_SOURCE_MEMORY = "source_memory";
    private static final String ASSET_PLAYLIST = "channels.m3u";
    private static final long OVERLAY_HIDE_DELAY_MS = 10000L;
    private static final long STARTUP_TIMEOUT_MS = 15000L;
    private static final long STALL_TIMEOUT_MS = 10000L;
    private static final long STALL_RETRY_RESET_MS = 20000L;
    private static final long SOURCE_PROBE_DEADLINE_MS = 4000L;
    private static final long SOURCE_FAILURE_COOLDOWN_MS = 5 * 60 * 1000L;
    private static final String STREAM_UA =
            "Mozilla/5.0 (Linux; Android 10; SM-G975F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService probeExecutor = Executors.newFixedThreadPool(4);
    private final List<Future<?>> probeFutures = new ArrayList<>();
    private final List<SourceProbe.Result> probeResults = new ArrayList<>();
    private final List<Channel> allChannels = new ArrayList<>();
    private final List<Channel> channels = new ArrayList<>();
    private final List<String> groupNames = new ArrayList<>();
    private final Map<String, Integer> groupCounts = new HashMap<>();
    private final Map<String, Long> sourceCooldownUntil = new HashMap<>();
    private final Map<String, String> preferredSourceMemory = new HashMap<>();

    private SharedPreferences prefs;
    private ExoPlayer player;
    private PlayerView playerView;
    private LinearLayout topBar;
    private LinearLayout channelPanel;
    private LinearLayout statusBox;
    private ProgressBar statusSpinner;
    private TextView statusText;
    private TextView channelName;
    private TextView channelMeta;
    private TextView clockText;
    private TextView bottomHint;
    private TextView diagnosticsText;
    private TextView switchToast;
    private TextView panelTitle;
    private TextView listStatus;
    private RecyclerView categoryList;
    private RecyclerView channelList;
    private CategoryAdapter categoryAdapter;
    private ChannelAdapter adapter;

    private String currentGroup = "全部";
    private Channel currentChannel;
    private int currentIndex = -1;
    private int currentSourceIndex = 0;
    private int sourceRetries = 0;
    private boolean sourceAdvancePending = false;
    private boolean listVisible = false;
    private boolean showingError = false;
    private long lastBackAt = 0;
    private boolean resumePlaybackOnResume = false;
    private boolean resumeSelectionOnResume = false;

    private boolean sourceStartedPlaying = false;
    private boolean stallRetryUsed = false;
    private int lastPlayerState = Player.STATE_IDLE;
    private long bufferingStartedAt = 0;
    private int channelBufferCount = 0;
    private int playbackRebufferCount = 0;
    private long maxBufferingMs = 0;
    private String lastIssue = "无";
    private long bandwidthEstimateBps = 0;
    private long droppedVideoFrames = 0;
    private String videoCodec = "未知";
    private int videoWidth = 0;
    private int videoHeight = 0;
    private int videoBitrate = 0;
    private boolean diagnosticsVisible = false;
    private boolean sourceSelectionActive = false;
    private int sourceSelectionToken = 0;
    private String lastSelectionInfo = "";

    private final Runnable hideToastRunnable = new Runnable() {
        @Override
        public void run() {
            if (switchToast != null) switchToast.setVisibility(View.GONE);
        }
    };

    private final Runnable hideOverlaysRunnable = new Runnable() {
        @Override
        public void run() {
            if (listVisible) return;
            hideOverlays();
        }
    };

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            if (clockText != null) {
                clockText.setText(new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date()));
            }
            ui.postDelayed(this, 30000);
        }
    };

    private final Runnable startupTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (currentChannel == null || player == null || sourceStartedPlaying) return;
            if (player.getPlaybackState() == Player.STATE_BUFFERING
                    && !player.isPlaying() && player.getPlayerError() == null) {
                lastIssue = "起播超时，切换线路";
                appendLog("startup timeout " + currentChannel.name + " source=" + (currentSourceIndex + 1)
                        + "/" + currentChannel.sourceCount());
                markSourceFailed(currentChannel, currentSourceIndex, "startup timeout");
                advanceSource();
                updateDiagnosticsUi();
            }
        }
    };

    private final Runnable stallTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (currentChannel == null || player == null || !sourceStartedPlaying) return;
            if (player.getPlaybackState() != Player.STATE_BUFFERING || player.isPlaying()) return;
            if (player.getPlayerError() != null) return;
            if (!stallRetryUsed) {
                stallRetryUsed = true;
                lastIssue = "播放缓冲超时，重试当前线路";
                appendLog("stall timeout " + currentChannel.name + " source=" + (currentSourceIndex + 1)
                        + "/" + currentChannel.sourceCount() + " bufferingMs=" + currentBufferingMs()
                        + " -> retry same source");
                showLoading("缓冲超时，正在重试当前线路…");
                ui.removeCallbacks(startupTimeoutRunnable);
                prepareSource(currentSourceIndex);
                ui.removeCallbacks(stallTimeoutRunnable);
                ui.postDelayed(stallTimeoutRunnable, STALL_TIMEOUT_MS);
                updateDiagnosticsUi();
            } else {
                lastIssue = "播放缓冲超时，切换线路";
                appendLog("stall retry failed " + currentChannel.name + " source=" + (currentSourceIndex + 1)
                        + "/" + currentChannel.sourceCount() + " bufferingMs=" + currentBufferingMs()
                        + " -> next source");
                markSourceFailed(currentChannel, currentSourceIndex, "stall retry failed");
                advanceSource();
                updateDiagnosticsUi();
            }
        }
    };

    private final Runnable stablePlaybackRunnable = new Runnable() {
        @Override
        public void run() {
            if (!sourceStartedPlaying || !player.isPlaying()) return;
            stallRetryUsed = false;
            appendLog("stall retry re-armed after stable playback");
            updateDiagnosticsUi();
        }
    };

    private final Runnable probeDeadlineRunnable = new Runnable() {
        @Override
        public void run() {
            if (!sourceSelectionActive || currentChannel == null) return;
            finishSourceSelection(currentChannel, sourceSelectionToken);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        hideSystemBars();
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        loadSourceCooldowns();
        loadSourceMemory();
        bindViews();
        setupPlayer();
        setupChannelList();
        clockTick.run();
        showOverlays();
        if (getIntent() != null && getIntent().getBooleanExtra("scan_sources", false)) {
            startSourceScan();
        } else {
            loadPlaylist();
        }
    }

    private void startSourceScan() {
        channelName.setText("源扫描");
        channelMeta.setText("诊断模式");
        showLoading("正在加载频道列表…");
        executor.execute(new Runnable() {
            @Override
            public void run() {
                List<Channel> parsed = null;
                try (InputStream in = getAssets().open(ASSET_PLAYLIST)) {
                    parsed = M3uParser.parse(in);
                } catch (Exception e) {
                    Log.e(TAG, "scan playlist load failed", e);
                }
                final List<Channel> result = parsed;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (result == null || result.isEmpty()) {
                            showError("扫描失败：频道列表为空");
                            return;
                        }
                        int total = 0;
                        for (Channel c : result) total += c.sources.size();
                        final int count = total;
                        showLoading("正在扫描源 0/" + count + "…");
                        SourceScanner.scan(MainActivity.this, result, ui, new SourceScanner.Callback() {
                            @Override
                            public void onProgress(int done, int total) {
                                if (statusText == null) return;
                                statusSpinner.setVisibility(View.VISIBLE);
                                statusText.setText("正在扫描源 " + done + "/" + total + "…");
                                statusBox.setVisibility(View.VISIBLE);
                            }

                            @Override
                            public void onFinished(String summary) {
                                if (statusText == null) return;
                                statusSpinner.setVisibility(View.GONE);
                                statusText.setText("源扫描完成：" + summary + "\n日志：files/scan.log");
                                statusBox.setVisibility(View.VISIBLE);
                            }
                        });
                    }
                });
            }
        });
    }

    private void bindViews() {
        playerView = findViewById(R.id.playerView);
        topBar = findViewById(R.id.topBar);
        channelName = findViewById(R.id.channelName);
        channelMeta = findViewById(R.id.channelMeta);
        clockText = findViewById(R.id.clockText);
        statusBox = findViewById(R.id.statusBox);
        statusSpinner = findViewById(R.id.statusSpinner);
        statusText = findViewById(R.id.statusText);
        switchToast = findViewById(R.id.switchToast);
        bottomHint = findViewById(R.id.bottomHint);
        diagnosticsText = findViewById(R.id.diagnosticsText);
        channelPanel = findViewById(R.id.channelPanel);
        panelTitle = findViewById(R.id.panelTitle);
        listStatus = findViewById(R.id.listStatus);
        categoryList = findViewById(R.id.categoryList);
        channelList = findViewById(R.id.channelList);
    }

    private void setupPlayer() {
        player = new ExoPlayer.Builder(this).build();
        player.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (isPlaying) {
                    ui.removeCallbacks(startupTimeoutRunnable);
                    ui.removeCallbacks(stallTimeoutRunnable);
                    finishBufferingMeasurement();
                    hideStatus();
                    scheduleOverlayHide();
                    sourceRetries = 0;
                    if (currentChannel != null && !hasVideoTrack()) {
                        if (!sourceAdvancePending) {
                            sourceAdvancePending = true;
                            appendLog("audio-only source " + (currentSourceIndex + 1) + "/" + currentChannel.sourceCount()
                                    + " for " + currentChannel.name);
                            markSourceFailed(currentChannel, currentSourceIndex, "audio-only");
                            showLoading("该线路没有画面，正在切换线路…");
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (currentChannel == null) return;
                                    sourceAdvancePending = false;
                                    advanceSource();
                                }
                            });
                        }
                        return;
                    }
                    sourceStartedPlaying = true;
                    clearSourceCooldown(currentChannel, currentSourceIndex);
                    rememberPreferredSource(currentChannel, currentSourceIndex);
                    if (stallRetryUsed) {
                        ui.removeCallbacks(stablePlaybackRunnable);
                        ui.postDelayed(stablePlaybackRunnable, STALL_RETRY_RESET_MS);
                    }
                    if (currentChannel != null) {
                        currentChannel.preferredSourceIndex = currentSourceIndex;
                        saveLastChannel(currentChannel);
                    }
                    Format format = player == null ? null : player.getVideoFormat();
                    updateVideoFormatInfo(format);
                    appendLog("playing " + (currentChannel == null ? "?" : currentChannel.name)
                            + " source=" + (currentSourceIndex + 1) + "/" + (currentChannel == null ? 0 : currentChannel.sourceCount())
                            + (format == null ? "" : " video=" + format.width + "x" + format.height + " codec=" + format.codecs)
                            + " buffers=" + channelBufferCount + " rebuffers=" + playbackRebufferCount);
                    updateDiagnosticsUi();
                }
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (player == null) return;
                appendLog("state " + state + " channel=" + (currentChannel == null ? "?" : currentChannel.name));
                boolean stateChanged = state != lastPlayerState;
                if (stateChanged) {
                    if (state == Player.STATE_BUFFERING) {
                        channelBufferCount++;
                        if (sourceStartedPlaying) {
                            playbackRebufferCount++;
                            ui.removeCallbacks(stablePlaybackRunnable);
                        }
                        if (bufferingStartedAt == 0) {
                            bufferingStartedAt = SystemClock.elapsedRealtime();
                        }
                        if (sourceStartedPlaying && !showingError && player.getPlayerError() == null) {
                            ui.removeCallbacks(stallTimeoutRunnable);
                            ui.postDelayed(stallTimeoutRunnable, STALL_TIMEOUT_MS);
                        }
                        appendLog("bufferStart ch=" + (currentChannel == null ? "?" : currentChannel.name)
                                + " source=" + (currentSourceIndex + 1)
                                + " started=" + sourceStartedPlaying
                                + " totalBuffers=" + channelBufferCount
                                + " rebuffers=" + playbackRebufferCount);
                    } else if (lastPlayerState == Player.STATE_BUFFERING) {
                        long bufferedFor = currentBufferingMs();
                        finishBufferingMeasurement();
                        ui.removeCallbacks(stallTimeoutRunnable);
                        appendLog("bufferEnd duration=" + bufferedFor
                                + " totalBuffers=" + channelBufferCount
                                + " rebuffers=" + playbackRebufferCount);
                    }
                    lastPlayerState = state;
                }
                if (state == Player.STATE_BUFFERING && stateChanged
                        && !showingError && player.getCurrentMediaItem() != null) {
                    showLoading("正在缓冲…");
                } else if (state == Player.STATE_ENDED) {
                    lastIssue = "直播已结束";
                    ui.removeCallbacks(startupTimeoutRunnable);
                    ui.removeCallbacks(stallTimeoutRunnable);
                    showError("直播已结束，按上下键切换频道，按确定键打开频道列表。");
                }
                updateDiagnosticsUi();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                handlePlayerError(error);
            }
        });
        player.addAnalyticsListener(new AnalyticsListener() {
            @Override
            public void onBandwidthEstimate(EventTime eventTime, int totalLoadTimeMs,
                                            long totalBytesLoaded, long bitrateEstimate) {
                if (bitrateEstimate > 0) bandwidthEstimateBps = bitrateEstimate;
                updateDiagnosticsUi();
            }

            @Override
            public void onDroppedVideoFrames(EventTime eventTime, int droppedFrames, long elapsedMs) {
                if (droppedFrames > 0) droppedVideoFrames += droppedFrames;
                updateDiagnosticsUi();
            }
        });
        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build();
        player.setAudioAttributes(audioAttributes, true);
        player.setHandleAudioBecomingNoisy(true);
        playerView.setPlayer(player);
        playerView.setFocusable(false);
        playerView.setFocusableInTouchMode(false);
        playerView.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    }

    private void setupChannelList() {
        categoryList.setLayoutManager(new LinearLayoutManager(this));
        categoryList.setItemAnimator(null);
        categoryList.setHasFixedSize(true);
        categoryAdapter = new CategoryAdapter(new CategoryAdapter.OnCategoryListener() {
            @Override
            public void onCategoryFocused(String group) {
                if (!group.equals(currentGroup)) applyGroup(group);
            }

            @Override
            public void onCategoryClick(String group) {
                if (!group.equals(currentGroup)) applyGroup(group);
                focusCurrentChannel();
            }
        });
        categoryList.setAdapter(categoryAdapter);

        channelList.setLayoutManager(new LinearLayoutManager(this));
        channelList.setItemAnimator(null);
        channelList.setHasFixedSize(true);
        adapter = new ChannelAdapter(new ChannelAdapter.OnChannelClickListener() {
            @Override
            public void onChannelClick(Channel channel, int position) {
                playChannel(channel, true);
            }
        });
        channelList.setAdapter(adapter);
    }

    private void loadPlaylist() {
        showLoading("正在加载频道列表…");
        executor.execute(new Runnable() {
            @Override
            public void run() {
                List<Channel> parsed = null;
                String error = null;
                try (InputStream in = getAssets().open(ASSET_PLAYLIST)) {
                    parsed = M3uParser.parse(in);
                } catch (Exception e) {
                    error = e.getMessage();
                    Log.e(TAG, "playlist load failed", e);
                }
                final List<Channel> result = parsed;
                final String message = error;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (result == null || result.isEmpty()) {
                            showError("频道列表加载失败：" + message);
                        } else {
                            onPlaylistLoaded(result);
                        }
                    }
                });
            }
        });
    }

    private void onPlaylistLoaded(List<Channel> list) {
        allChannels.clear();
        allChannels.addAll(list);
        appendLog("playlist loaded channels=" + allChannels.size());
        LinkedHashSet<String> groups = new LinkedHashSet<>();
        groups.add("全部");
        for (Channel c : allChannels) groups.add(c.group);
        groupNames.clear();
        groupNames.addAll(groups);
        groupCounts.clear();
        groupCounts.put("全部", allChannels.size());
        for (Channel c : allChannels) {
            Integer count = groupCounts.get(c.group);
            groupCounts.put(c.group, count == null ? 1 : count + 1);
        }
        Log.d(TAG, "playlist loaded channels=" + allChannels.size() + " groups=" + groupNames.size());

        String savedGroup = prefs.getString("group", "全部");
        if (!groupNames.contains(savedGroup)) savedGroup = "全部";
        Channel saved = findById(prefs.getString("last_channel_id", null));
        String initialGroup = saved != null && groupNames.contains(saved.group) ? saved.group : savedGroup;
        currentGroup = initialGroup;
        categoryAdapter.submit(new ArrayList<>(groupNames), new HashMap<>(groupCounts), currentGroup);
        applyGroup(currentGroup);
        if (saved != null) {
            playChannel(saved, false);
        } else if (!channels.isEmpty()) {
            playChannel(channels.get(0), false);
        } else {
            showError("频道列表为空");
        }
    }

    private void applyGroup(String group) {
        if (!groupNames.contains(group)) group = "全部";
        currentGroup = group;
        prefs.edit().putString("group", group).apply();
        channels.clear();
        for (Channel c : allChannels) {
            if ("全部".equals(group) || group.equals(c.group)) channels.add(c);
        }
        currentIndex = findIndexById(currentId());
        adapter.submit(new ArrayList<>(channels), currentId());
        if (listVisible) channelList.scrollToPosition(0);
        if (categoryAdapter != null) categoryAdapter.setSelected(group);
        panelTitle.setText("频道 " + channels.size());
        listStatus.setText("共 " + channels.size() + " 个频道" + ("全部".equals(group) ? "" : " · " + group));
    }

    private Channel findById(String id) {
        if (id == null) return null;
        for (Channel c : allChannels) {
            if (id.equals(c.id)) return c;
        }
        return null;
    }

    private String currentId() {
        return currentChannel == null ? null : currentChannel.id;
    }

    private int findIndexById(String id) {
        if (id == null) return -1;
        for (int i = 0; i < channels.size(); i++) {
            if (id.equals(channels.get(i).id)) return i;
        }
        return -1;
    }

    private void saveLastChannel(Channel channel) {
        if (channel == null) return;
        prefs.edit().putString("last_channel_id", channel.id).apply();
    }

    private void updateChannelUi() {
        if (currentChannel == null) {
            channelName.setText("正在加载频道…");
            channelMeta.setText("zhiboApk · 直播");
            return;
        }
        channelName.setText(currentChannel.name);
        String group = currentChannel.group == null || currentChannel.group.isEmpty() ? "其他" : currentChannel.group;
        int count = currentChannel.sourceCount();
        channelMeta.setText(group + " · " + (count > 1 ? count + " 条线路" : "单线路"));
    }

    private void requestFocusCurrent() {
        if (!listVisible || channelList == null) return;
        final int pos = (currentIndex >= 0 && currentIndex < channels.size()) ? currentIndex : 0;
        channelList.scrollToPosition(pos);
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                focusItem(pos, 12);
            }
        }, 80);
    }

    private void focusItem(final int pos, final int attempts) {
        if (!listVisible || channelList == null || attempts <= 0) return;
        RecyclerView.ViewHolder vh = channelList.findViewHolderForAdapterPosition(pos);
        if (vh != null) {
            vh.itemView.requestFocus();
            return;
        }
        if (adapter.getItemCount() == 0) {
            focusCurrentCategory();
            return;
        }
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                focusItem(pos, attempts - 1);
            }
        }, 80);
    }

    private void focusCurrentCategory() {
        if (!listVisible || categoryList == null) return;
        int pos = currentCategoryIndex();
        categoryList.scrollToPosition(pos);
        final int target = pos;
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                focusCategoryItem(target, 12);
            }
        }, 60);
    }

    private int currentCategoryIndex() {
        int pos = groupNames.indexOf(currentGroup);
        return pos < 0 ? 0 : pos;
    }

    private void scrollCategoryToCurrent() {
        if (categoryList != null) categoryList.scrollToPosition(currentCategoryIndex());
    }

    private void focusCategoryItem(final int pos, final int attempts) {
        if (!listVisible || categoryList == null || attempts <= 0) return;
        RecyclerView.ViewHolder vh = categoryList.findViewHolderForAdapterPosition(pos);
        if (vh != null) {
            vh.itemView.requestFocus();
            return;
        }
        if (categoryAdapter.getItemCount() == 0) return;
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                focusCategoryItem(pos, attempts - 1);
            }
        }, 80);
    }

    private void focusCurrentChannel() {
        if (!listVisible || channelList == null) return;
        if (channels.isEmpty()) {
            focusCurrentCategory();
        } else {
            requestFocusCurrent();
        }
    }

    private void showPanel() {
        if (listVisible) return;
        listVisible = true;
        channelPanel.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideOverlaysRunnable);
        if (topBar != null) topBar.setVisibility(View.VISIBLE);
        if (bottomHint != null) bottomHint.setVisibility(View.GONE);
        adapter.submit(new ArrayList<>(channels), currentId());
        scrollCategoryToCurrent();
        if (channels.isEmpty()) {
            focusCurrentCategory();
        } else {
            requestFocusCurrent();
        }
    }

    private void hidePanel() {
        if (!listVisible) return;
        listVisible = false;
        channelPanel.setVisibility(View.GONE);
        showOverlays();
        View root = findViewById(R.id.root);
        if (root != null) root.requestFocus();
    }

    private void showOverlays() {
        if (topBar != null) topBar.setVisibility(View.VISIBLE);
        if (!listVisible && bottomHint != null) bottomHint.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideOverlaysRunnable);
        if (!listVisible) {
            ui.postDelayed(hideOverlaysRunnable, OVERLAY_HIDE_DELAY_MS);
        }
    }

    private void hideOverlays() {
        ui.removeCallbacks(hideOverlaysRunnable);
        if (topBar != null) topBar.setVisibility(View.GONE);
        if (bottomHint != null) bottomHint.setVisibility(View.GONE);
    }

    private void scheduleOverlayHide() {
        ui.removeCallbacks(hideOverlaysRunnable);
        if (!listVisible) {
            ui.postDelayed(hideOverlaysRunnable, OVERLAY_HIDE_DELAY_MS);
        }
    }

    private void switchChannel(int delta) {
        if (channels.isEmpty()) {
            if (player != null && player.getCurrentMediaItem() == null) {
                showSwitchToast("频道列表尚未加载完成");
            }
            return;
        }
        int idx;
        if (currentIndex >= 0 && currentIndex < channels.size()) {
            idx = currentIndex;
        } else if (delta > 0) {
            idx = -1;
        } else {
            idx = channels.size();
        }
        int next = (idx + delta + channels.size()) % channels.size();
        Channel target = channels.get(next);
        playChannel(target, true);
        showSwitchToast("LIVE  " + target.name + "   " + (next + 1) + "/" + channels.size());
    }

    private void playChannel(final Channel channel, boolean userInitiated) {
        if (channel == null || channel.sources.isEmpty()) return;
        boolean same = currentChannel != null && channel.id.equals(currentChannel.id);
        if (same && player != null && player.getPlayerError() == null
                && player.getPlaybackState() != Player.STATE_IDLE
                && player.getPlaybackState() != Player.STATE_ENDED) {
            if (listVisible) hidePanel();
            return;
        }
        currentChannel = channel;
        currentIndex = findIndexById(channel.id);
        currentSourceIndex = channel.preferredSourceIndex;
        if (currentSourceIndex < 0 || currentSourceIndex >= channel.sources.size()) currentSourceIndex = 0;
        sourceRetries = 0;
        showingError = false;
        resetChannelDiagnostics();
        if (listVisible) hidePanel();
        updateChannelUi();
        adapter.setCurrentId(channel.id);
        saveLastChannel(channel);
        cancelSourceSelection();
        if (channel.sourceCount() > 1) {
            if (!tryPlayRememberedSource(channel)) startSourceSelection(channel);
        } else {
            lastSelectionInfo = "单线路，无需探测";
            playSource(currentSourceIndex);
        }
    }

    private boolean tryPlayRememberedSource(final Channel channel) {
        if (channel == null || channel.sourceCount() <= 1) return false;
        String rememberedUrl = preferredSourceMemory.get(channel.id);
        if (rememberedUrl == null || rememberedUrl.isEmpty()) return false;
        int index = -1;
        for (int i = 0; i < channel.sources.size(); i++) {
            if (rememberedUrl.equals(channel.sources.get(i).url)) {
                index = i;
                break;
            }
        }
        if (index < 0 || isSourceCoolingDown(channel, index)) {
            preferredSourceMemory.remove(channel.id);
            saveSourceMemory();
            return false;
        }
        if (index > 0) {
            List<StreamSource> reordered = new ArrayList<>();
            reordered.add(channel.sources.get(index));
            for (int i = 0; i < channel.sources.size(); i++) {
                if (i != index) reordered.add(channel.sources.get(i));
            }
            channel.sources.clear();
            channel.sources.addAll(reordered);
        }
        channel.preferredSourceIndex = 0;
        lastSelectionInfo = "沿用上次优选线路，跳过测速";
        appendLog("select memory " + channel.name + " url=" + rememberedUrl);
        playSource(0);
        return true;
    }

    private void cancelSourceSelection() {
        sourceSelectionActive = false;
        sourceSelectionToken++;
        ui.removeCallbacks(probeDeadlineRunnable);
        for (Future<?> future : probeFutures) future.cancel(true);
        probeFutures.clear();
        probeResults.clear();
    }

    private void stopPlaybackForSelection() {
        ui.removeCallbacks(startupTimeoutRunnable);
        ui.removeCallbacks(stallTimeoutRunnable);
        ui.removeCallbacks(stablePlaybackRunnable);
        finishBufferingMeasurement();
        sourceStartedPlaying = false;
        stallRetryUsed = false;
        lastPlayerState = Player.STATE_IDLE;
        resetVideoFormatInfo();
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
        updateDiagnosticsUi();
    }

    private void startSourceSelection(final Channel channel) {
        cancelSourceSelection();
        final int token = ++sourceSelectionToken;
        sourceSelectionActive = true;
        probeResults.clear();
        stopPlaybackForSelection();
        lastSelectionInfo = "正在探测 " + channel.sourceCount() + " 条线路…";
        showLoading("正在优选线路…");
        appendLog("select start " + channel.name + " candidates=" + channel.sourceCount());
        updateDiagnosticsUi();
        ui.removeCallbacks(probeDeadlineRunnable);
        ui.postDelayed(probeDeadlineRunnable, SOURCE_PROBE_DEADLINE_MS);
        for (int i = 0; i < channel.sources.size(); i++) {
            final int index = i;
            final StreamSource source = channel.sources.get(i);
            try {
                Future<?> future = probeExecutor.submit(new Runnable() {
                    @Override
                    public void run() {
                        final SourceProbe.Result result = SourceProbe.probe(index, source);
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (!sourceSelectionActive || sourceSelectionToken != token
                                        || currentChannel != channel) {
                                    return;
                                }
                                probeResults.add(result);
                                appendLog("probe " + channel.name + " line=" + (index + 1) + "/"
                                        + channel.sourceCount() + " " + result.logText());
                                if (probeResults.size() >= channel.sourceCount()) {
                                    ui.removeCallbacks(probeDeadlineRunnable);
                                    finishSourceSelection(channel, token);
                                }
                            }
                        });
                    }
                });
                probeFutures.add(future);
            } catch (Exception e) {
                appendLog("probe submit failed " + channel.name + " line=" + (index + 1) + ": " + e);
            }
        }
    }

    private void finishSourceSelection(final Channel channel, final int token) {
        if (!sourceSelectionActive || token != sourceSelectionToken || currentChannel != channel) return;
        sourceSelectionActive = false;
        sourceSelectionToken++;
        ui.removeCallbacks(probeDeadlineRunnable);
        for (Future<?> future : probeFutures) future.cancel(true);
        probeFutures.clear();
        int count = channel.sourceCount();
        int okCount = 0;
        for (SourceProbe.Result result : probeResults) {
            if (result != null && result.ok) okCount++;
        }
        boolean[] penalized = new boolean[count];
        for (int i = 0; i < count; i++) {
            penalized[i] = isSourceCoolingDown(channel, i);
        }
        List<Integer> order = SourceProbe.rankIndices(count, probeResults, penalized);
        SourceProbe.Result first = null;
        for (SourceProbe.Result result : probeResults) {
            if (result != null && result.index == order.get(0)) {
                first = result;
                break;
            }
        }
        if (first == null || !first.ok) {
            int fallback = channel.preferredSourceIndex;
            if (fallback < 0 || fallback >= count) fallback = 0;
            lastSelectionInfo = "探测 " + count + " 条，无可用结果，回退 " + (fallback + 1) + "/" + count;
            lastIssue = "选线探测未完成，回退原线路";
            appendLog("select fallback " + channel.name + " " + lastSelectionInfo);
            probeResults.clear();
            playSource(fallback);
            updateDiagnosticsUi();
            return;
        }
        List<StreamSource> reordered = new ArrayList<>();
        for (int originalIndex : order) reordered.add(channel.sources.get(originalIndex));
        channel.sources.clear();
        channel.sources.addAll(reordered);
        channel.preferredSourceIndex = 0;
        lastSelectionInfo = "探测 " + count + " 条，成功 " + okCount + " 条，已按实测排序";
        appendLog("select best " + channel.name + " original=" + (order.get(0) + 1)
                + "/" + count + " order=" + order + " " + lastSelectionInfo);
        probeResults.clear();
        playSource(0);
        updateDiagnosticsUi();
    }

    private void switchSource(int delta) {
        if (currentChannel == null) return;
        int count = currentChannel.sources.size();
        if (count <= 1) {
            showSwitchToast("该频道只有一条线路");
            return;
        }
        int next = (currentSourceIndex + delta + count) % count;
        currentChannel.preferredSourceIndex = next;
        sourceRetries = 0;
        showSwitchToast("线路 " + (next + 1) + "/" + count);
        playSource(next);
    }

    private void playSource(int index) {
        if (currentChannel == null || player == null) return;
        boolean interruptedSelection = sourceSelectionActive;
        cancelSourceSelection();
        if (interruptedSelection) {
            lastSelectionInfo = "已取消自动优选，使用当前线路";
        }
        if (index < 0 || index >= currentChannel.sources.size()) {
            lastIssue = "该频道所有线路均不可用";
            showError("播放失败：该频道所有线路均不可用。\n按上下键切换频道，按确定键打开频道列表。");
            updateDiagnosticsUi();
            return;
        }
        finishBufferingMeasurement();
        ui.removeCallbacks(startupTimeoutRunnable);
        ui.removeCallbacks(stallTimeoutRunnable);
        ui.removeCallbacks(stablePlaybackRunnable);
        sourceStartedPlaying = false;
        stallRetryUsed = false;
        lastPlayerState = Player.STATE_IDLE;
        resetVideoFormatInfo();
        prepareSource(index);
        ui.postDelayed(startupTimeoutRunnable, STARTUP_TIMEOUT_MS);
        updateDiagnosticsUi();
    }

    private void prepareSource(int index) {
        if (currentChannel == null || player == null) return;
        if (index < 0 || index >= currentChannel.sources.size()) return;
        currentSourceIndex = index;
        sourceAdvancePending = false;
        StreamSource source = currentChannel.sources.get(index);
        int total = currentChannel.sources.size();
        showLoading("正在连接 " + currentChannel.name + (total > 1 ? "  (" + (index + 1) + "/" + total + ")" : "") + "…");
        appendLog("play " + currentChannel.name + " source=" + (index + 1) + "/" + total + " url=" + source.url);
        try {
            DefaultHttpDataSource.Factory dataSourceFactory = new DefaultHttpDataSource.Factory()
                    .setUserAgent(STREAM_UA)
                    .setConnectTimeoutMs(15000)
                    .setReadTimeoutMs(15000)
                    .setAllowCrossProtocolRedirects(true);
            Map<String, String> headers = new HashMap<>();
            if (source.headers != null && !source.headers.isEmpty()) headers.putAll(source.headers);
            if (!headers.isEmpty()) dataSourceFactory.setDefaultRequestProperties(headers);

            String lower = source.url.toLowerCase(Locale.US);
            boolean dash = lower.contains(".mpd");
            boolean progressive = lower.contains(".mp4") || lower.contains(".flv")
                    || lower.contains(".webm") || lower.contains(".mkv")
                    || lower.contains(".ts") || lower.contains(".m2ts");
            MediaSource mediaSource;
            if (dash) {
                MediaItem item = new MediaItem.Builder()
                        .setUri(source.url)
                        .setMimeType(MimeTypes.APPLICATION_MPD)
                        .build();
                mediaSource = new DashMediaSource.Factory(dataSourceFactory).createMediaSource(item);
            } else if (progressive) {
                mediaSource = new ProgressiveMediaSource.Factory(dataSourceFactory)
                        .createMediaSource(MediaItem.fromUri(source.url));
            } else {
                MediaItem item = new MediaItem.Builder()
                        .setUri(source.url)
                        .setMimeType(MimeTypes.APPLICATION_M3U8)
                        .build();
                mediaSource = new HlsMediaSource.Factory(dataSourceFactory)
                        .setAllowChunklessPreparation(true)
                        .createMediaSource(item);
            }
            showingError = false;
            player.setMediaSource(mediaSource);
            player.prepare();
            player.setPlayWhenReady(true);
        } catch (Exception e) {
            Log.e(TAG, "playSource failed", e);
            lastIssue = "无法开始播放：" + e.getMessage();
            showError("无法开始播放：" + e.getMessage());
            updateDiagnosticsUi();
        }
    }

    private void handlePlayerError(PlaybackException error) {
        if (currentChannel == null) {
            lastIssue = "播放失败";
            showError("播放失败，请按确定键打开频道列表。");
            updateDiagnosticsUi();
            return;
        }
        ui.removeCallbacks(startupTimeoutRunnable);
        ui.removeCallbacks(stallTimeoutRunnable);
        ui.removeCallbacks(stablePlaybackRunnable);
        finishBufferingMeasurement();
        lastIssue = "播放错误：" + error.getErrorCodeName();
        Log.e(TAG, "player error: " + error.getErrorCodeName() + " " + error.getMessage());
        appendLog("playerError " + error.getErrorCodeName() + " msg=" + error.getMessage() + " cause=" + error.getCause());
        if (sourceRetries < 1) {
            sourceRetries++;
            final Channel channelAtRetry = currentChannel;
            final int sourceAtRetry = currentSourceIndex;
            appendLog("retry source " + (sourceAtRetry + 1) + " for " + channelAtRetry.name);
            showLoading("线路异常，正在重试…");
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (currentChannel == channelAtRetry && currentSourceIndex == sourceAtRetry
                            && player != null && player.getPlayerError() != null) {
                        playSource(sourceAtRetry);
                    }
                }
            }, 1000);
            updateDiagnosticsUi();
            return;
        }
        markSourceFailed(currentChannel, currentSourceIndex, "player error " + error.getErrorCodeName());
        sourceRetries = 0;
        advanceSource();
    }

    private void advanceSource() {
        if (currentChannel == null) return;
        ui.removeCallbacks(startupTimeoutRunnable);
        ui.removeCallbacks(stallTimeoutRunnable);
        ui.removeCallbacks(stablePlaybackRunnable);
        finishBufferingMeasurement();
        sourceRetries = 0;
        int next = currentSourceIndex + 1;
        if (next < currentChannel.sources.size()) {
            showLoading("当前线路不可用，正在切换线路 " + (next + 1) + "…");
            playSource(next);
        } else {
            currentChannel.preferredSourceIndex = 0;
            lastIssue = "该频道所有线路均不可用";
            showError("播放失败：该频道所有线路均不可用。\n按上下键切换频道，按确定键打开频道列表。");
            updateDiagnosticsUi();
        }
    }

    private boolean hasVideoTrack() {
        if (player == null) return false;
        Tracks tracks = player.getCurrentTracks();
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() == C.TRACK_TYPE_VIDEO && group.isSelected()) return true;
        }
        return false;
    }

    private void resetChannelDiagnostics() {
        channelBufferCount = 0;
        playbackRebufferCount = 0;
        maxBufferingMs = 0;
        bufferingStartedAt = 0;
        lastIssue = "无";
        lastSelectionInfo = "";
        bandwidthEstimateBps = 0;
        droppedVideoFrames = 0;
        resetVideoFormatInfo();
        updateDiagnosticsUi();
    }

    private void resetVideoFormatInfo() {
        videoCodec = "未知";
        videoWidth = 0;
        videoHeight = 0;
        videoBitrate = 0;
    }

    private void finishBufferingMeasurement() {
        if (bufferingStartedAt <= 0) return;
        long duration = SystemClock.elapsedRealtime() - bufferingStartedAt;
        maxBufferingMs = Math.max(maxBufferingMs, duration);
        bufferingStartedAt = 0;
    }

    private long currentBufferingMs() {
        if (bufferingStartedAt <= 0) return 0L;
        return SystemClock.elapsedRealtime() - bufferingStartedAt;
    }

    private void updateVideoFormatInfo(Format format) {
        if (format == null) return;
        if (format.width > 0 && format.height > 0) {
            videoWidth = format.width;
            videoHeight = format.height;
        }
        if (format.bitrate > 0) videoBitrate = format.bitrate;
        String codec = readableCodec(format);
        if (!"未知".equals(codec)) videoCodec = codec;
    }

    private String readableCodec(Format format) {
        if (format == null) return "未知";
        String mime = format.sampleMimeType == null ? "" : format.sampleMimeType;
        String base;
        if ("video/avc".equals(mime)) {
            base = "H.264";
        } else if ("video/hevc".equals(mime)) {
            base = "H.265";
        } else if ("video/av01".equals(mime)) {
            base = "AV1";
        } else if ("video/vp9".equals(mime)) {
            base = "VP9";
        } else if ("video/mp4v-es".equals(mime)) {
            base = "MPEG-4";
        } else if (format.codecs != null && !format.codecs.isEmpty()) {
            base = format.codecs;
        } else {
            base = mime.isEmpty() ? "未知" : mime;
        }
        if (format.codecs != null && !format.codecs.isEmpty() && !base.equals(format.codecs)) {
            return base + " (" + format.codecs + ")";
        }
        return base;
    }

    private String sourceHost(String url) {
        try {
            String host = Uri.parse(url).getHost();
            return host == null || host.isEmpty() ? "未知" : host;
        } catch (Exception e) {
            return "未知";
        }
    }

    private String sourceKey(Channel channel, StreamSource source) {
        if (channel == null || source == null) return "";
        return channel.id + "|" + source.url;
    }

    private boolean isSourceCoolingDown(Channel channel, int index) {
        if (channel == null || index < 0 || index >= channel.sources.size()) return false;
        Long until = sourceCooldownUntil.get(sourceKey(channel, channel.sources.get(index)));
        return until != null && until > System.currentTimeMillis();
    }

    private void markSourceFailed(Channel channel, int index, String reason) {
        if (channel == null || index < 0 || index >= channel.sources.size()) return;
        StreamSource source = channel.sources.get(index);
        long until = System.currentTimeMillis() + SOURCE_FAILURE_COOLDOWN_MS;
        sourceCooldownUntil.put(sourceKey(channel, source), until);
        saveSourceCooldowns();
        appendLog("source cooldown " + channel.name + " line=" + (index + 1) + "/" + channel.sourceCount()
                + " reason=" + reason + " for=" + (SOURCE_FAILURE_COOLDOWN_MS / 1000L) + "s");
        if (source.url.equals(preferredSourceMemory.get(channel.id))) {
            preferredSourceMemory.remove(channel.id);
            saveSourceMemory();
            appendLog("forget preferred " + channel.name + " after failure");
        }
    }

    private void clearSourceCooldown(Channel channel, int index) {
        if (channel == null || index < 0 || index >= channel.sources.size()) return;
        String key = sourceKey(channel, channel.sources.get(index));
        if (sourceCooldownUntil.remove(key) != null) saveSourceCooldowns();
    }

    private void rememberPreferredSource(Channel channel, int index) {
        if (channel == null || index < 0 || index >= channel.sources.size()) return;
        String url = channel.sources.get(index).url;
        String old = preferredSourceMemory.get(channel.id);
        if (url.equals(old)) return;
        preferredSourceMemory.put(channel.id, url);
        saveSourceMemory();
        appendLog("remember preferred " + channel.name + " line=" + (index + 1) + "/" + channel.sourceCount()
                + " url=" + url);
    }

    private void loadSourceMemory() {
        preferredSourceMemory.clear();
        try {
            String raw = prefs.getString(PREFS_SOURCE_MEMORY, "");
            if (raw == null || raw.isEmpty()) return;
            JSONObject json = new JSONObject(raw);
            Iterator<String> keys = json.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                String value = json.optString(key, "");
                if (value != null && !value.isEmpty()) preferredSourceMemory.put(key, value);
            }
        } catch (Exception e) {
            appendLog("load source memory failed: " + e);
        }
    }

    private void saveSourceMemory() {
        try {
            JSONObject json = new JSONObject();
            for (Map.Entry<String, String> entry : preferredSourceMemory.entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                    json.put(entry.getKey(), entry.getValue());
                }
            }
            prefs.edit().putString(PREFS_SOURCE_MEMORY, json.toString()).apply();
        } catch (Exception e) {
            appendLog("save source memory failed: " + e);
        }
    }

    private void loadSourceCooldowns() {
        sourceCooldownUntil.clear();
        try {
            String raw = prefs.getString(PREFS_SOURCE_COOLDOWNS, "");
            if (raw == null || raw.isEmpty()) return;
            JSONObject json = new JSONObject(raw);
            long now = System.currentTimeMillis();
            Iterator<String> keys = json.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                long until = json.optLong(key, 0L);
                if (until > now) sourceCooldownUntil.put(key, until);
            }
        } catch (Exception e) {
            appendLog("load source cooldowns failed: " + e);
        }
    }

    private void saveSourceCooldowns() {
        try {
            JSONObject json = new JSONObject();
            long now = System.currentTimeMillis();
            Iterator<Map.Entry<String, Long>> iterator = sourceCooldownUntil.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, Long> entry = iterator.next();
                if (entry.getValue() == null || entry.getValue() <= now) {
                    iterator.remove();
                } else {
                    json.put(entry.getKey(), entry.getValue());
                }
            }
            prefs.edit().putString(PREFS_SOURCE_COOLDOWNS, json.toString()).apply();
        } catch (Exception e) {
            appendLog("save source cooldowns failed: " + e);
        }
    }

    private String durationText(long ms) {
        if (ms <= 0) return "—";
        return String.format(Locale.CHINA, "%.1f 秒", ms / 1000.0);
    }

    private String bitrateText(long bps) {
        if (bps <= 0) return "—";
        return String.format(Locale.CHINA, "%.1f Mbps", bps / 1000000.0);
    }

    private String buildDiagnosticsText() {
        StringBuilder sb = new StringBuilder();
        sb.append("诊断信息（信息/0 关闭）\n");
        if (currentChannel == null) {
            sb.append("等待频道加载…");
            return sb.toString();
        }
        String group = currentChannel.group == null || currentChannel.group.isEmpty()
                ? "其他" : currentChannel.group;
        StreamSource source = currentSourceIndex >= 0 && currentSourceIndex < currentChannel.sources.size()
                ? currentChannel.sources.get(currentSourceIndex) : null;
        String resolution = videoWidth > 0 && videoHeight > 0
                ? videoWidth + "×" + videoHeight : "未知";
        sb.append("频道：").append(currentChannel.name).append(" · ").append(group).append("\n");
        sb.append("线路：").append(currentSourceIndex + 1).append("/").append(currentChannel.sourceCount())
                .append(" · ").append(source == null ? "未知" : sourceHost(source.url)).append("\n");
        if (lastSelectionInfo != null && !lastSelectionInfo.isEmpty()) {
            sb.append("选线：").append(lastSelectionInfo).append("\n");
        }
        sb.append("视频：").append(videoCodec).append(" · ").append(resolution);
        if (videoBitrate > 0) sb.append(" · ").append(bitrateText(videoBitrate));
        sb.append("\n");
        long activeBufferMs = currentBufferingMs();
        long shownMaxBufferMs = Math.max(maxBufferingMs, activeBufferMs);
        sb.append("缓冲：").append(channelBufferCount).append(" 次（播放中 ")
                .append(playbackRebufferCount).append(" 次）· 最长 ")
                .append(durationText(shownMaxBufferMs)).append("\n");
        sb.append("当前缓冲：").append(durationText(activeBufferMs))
                .append(" · 丢帧：").append(droppedVideoFrames).append("\n");
        sb.append("估计带宽：").append(bitrateText(bandwidthEstimateBps)).append("\n");
        sb.append("最近异常：").append(lastIssue == null ? "无" : lastIssue);
        return sb.toString();
    }

    private void updateDiagnosticsUi() {
        if (diagnosticsText == null) return;
        if (!diagnosticsVisible) {
            diagnosticsText.setVisibility(View.GONE);
            return;
        }
        if (player != null) updateVideoFormatInfo(player.getVideoFormat());
        diagnosticsText.setText(buildDiagnosticsText());
        diagnosticsText.setVisibility(View.VISIBLE);
    }

    private void toggleDiagnostics() {
        diagnosticsVisible = !diagnosticsVisible;
        updateDiagnosticsUi();
        if (diagnosticsVisible) {
            appendLog("diagnostics show " + buildDiagnosticsText().replace("\n", " | "));
        } else {
            appendLog("diagnostics hide");
        }
    }

    private void appendLog(String message) {
        try {
            File file = new File(getFilesDir(), "zhibo.log");
            if (file.length() > 512 * 1024) file.delete();
            FileWriter writer = new FileWriter(file, true);
            writer.write(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + " " + message + "\n");
            writer.close();
        } catch (Exception ignored) {
        }
    }

    private void showLoading(String message) {
        if (statusBox == null) return;
        showingError = false;
        statusSpinner.setVisibility(View.VISIBLE);
        statusText.setText(message);
        statusBox.setVisibility(View.VISIBLE);
    }

    private void showError(String message) {
        if (statusBox == null) return;
        showingError = true;
        statusSpinner.setVisibility(View.GONE);
        statusText.setText(message);
        statusBox.setVisibility(View.VISIBLE);
    }

    private void hideStatus() {
        if (statusBox == null) return;
        showingError = false;
        statusBox.setVisibility(View.GONE);
    }

    private void showSwitchToast(String message) {
        if (switchToast == null) return;
        switchToast.setText(message);
        switchToast.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideToastRunnable);
        ui.postDelayed(hideToastRunnable, 1800);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (listVisible && event.getAction() == KeyEvent.ACTION_DOWN) {
            View focused = getCurrentFocus();
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT && isFocusInside(focused, channelList)) {
                focusCurrentCategory();
                return true;
            }
            if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT && isFocusInside(focused, categoryList)) {
                focusCurrentChannel();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean isFocusInside(View focused, View container) {
        if (focused == null || container == null) return false;
        View current = focused;
        while (current != null) {
            if (current == container) return true;
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        appendLog("keyDown " + keyCode + " listVisible=" + listVisible);
        if (keyCode == KeyEvent.KEYCODE_INFO
                || keyCode == KeyEvent.KEYCODE_0
                || keyCode == KeyEvent.KEYCODE_NUMPAD_0) {
            if (event.getRepeatCount() == 0) toggleDiagnostics();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (listVisible) hidePanel();
            else showPanel();
            return true;
        }
        if (listVisible) {
            if (topBar != null) topBar.setVisibility(View.VISIBLE);
            return super.onKeyDown(keyCode, event);
        }
        showOverlays();
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                switchChannel(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                switchChannel(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                switchSource(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                switchSource(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                showPanel();
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    @Override
    public void onBackPressed() {
        if (listVisible) {
            hidePanel();
            return;
        }
        showOverlays();
        long now = System.currentTimeMillis();
        if (now - lastBackAt < 2000) {
            super.onBackPressed();
        } else {
            lastBackAt = now;
            showSwitchToast("再按一次返回键退出");
        }
    }

    private void hideSystemBars() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sourceSelectionActive) {
            cancelSourceSelection();
            resumeSelectionOnResume = true;
        }
        ui.removeCallbacks(startupTimeoutRunnable);
        ui.removeCallbacks(stallTimeoutRunnable);
        ui.removeCallbacks(stablePlaybackRunnable);
        finishBufferingMeasurement();
        if (player != null) {
            resumePlaybackOnResume = player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_IDLE;
            player.setPlayWhenReady(false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        if (resumeSelectionOnResume) {
            resumeSelectionOnResume = false;
            if (currentChannel != null) {
                if (currentChannel.sourceCount() > 1) {
                    startSourceSelection(currentChannel);
                } else {
                    lastSelectionInfo = "单线路，无需探测";
                    playSource(currentChannel.preferredSourceIndex);
                }
            }
            return;
        }
        if (player != null && resumePlaybackOnResume && player.getPlayerError() == null) {
            player.setPlayWhenReady(true);
            if (player.getPlaybackState() == Player.STATE_BUFFERING) {
                ui.removeCallbacks(startupTimeoutRunnable);
                ui.removeCallbacks(stallTimeoutRunnable);
                if (sourceStartedPlaying) {
                    if (bufferingStartedAt == 0) bufferingStartedAt = SystemClock.elapsedRealtime();
                    ui.postDelayed(stallTimeoutRunnable, STALL_TIMEOUT_MS);
                } else {
                    ui.postDelayed(startupTimeoutRunnable, STARTUP_TIMEOUT_MS);
                }
            }
            updateDiagnosticsUi();
        }
    }

    @Override
    protected void onDestroy() {
        cancelSourceSelection();
        probeExecutor.shutdownNow();
        ui.removeCallbacksAndMessages(null);
        if (player != null) {
            player.release();
            player = null;
        }
        executor.shutdownNow();
        super.onDestroy();
    }
}
