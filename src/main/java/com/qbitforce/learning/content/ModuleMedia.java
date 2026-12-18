package com.qbitforce.learning.content;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "module_media")
public class ModuleMedia {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @OneToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "module_id", nullable = false, unique = true)
  private CourseNode module;

  @Column(name = "media_type", nullable = false, length = 20)
  private String mediaType;

  @Column(name = "source_url", length = 2000)
  private String sourceUrl;

  @Column(length = 20)
  private String provider;

  @Column(name = "video_id", length = 120)
  private String videoId;

  @Column(name = "video_title", length = 200)
  private String videoTitle;

  @Column(name = "duration_seconds")
  private Integer durationSeconds;

  @Column(name = "start_seconds")
  private Integer startSeconds;

  @Column(name = "transcript_note", length = 2000)
  private String transcriptNote;

  @Column(name = "thumbnail_url", length = 2000)
  private String thumbnailUrl;

  @Column(name = "captions_url", length = 2000)
  private String captionsUrl;

  @Column(name = "mux_asset_id", length = 120)
  private String muxAssetId;

  @Column(name = "mux_playback_id", length = 120)
  private String muxPlaybackId;

  @Column(name = "mux_status", length = 20)
  private String muxStatus;

  @Column(name = "text_status", nullable = false, length = 20)
  private String textStatus;

  @Column(name = "video_status", nullable = false, length = 20)
  private String videoStatus;

  @Column(name = "quiz_status", nullable = false, length = 20)
  private String quizStatus;

  public Long getId() {
    return id;
  }

  public CourseNode getModule() {
    return module;
  }

  public void setModule(CourseNode module) {
    this.module = module;
  }

  public String getMediaType() {
    return mediaType;
  }

  public void setMediaType(String mediaType) {
    this.mediaType = mediaType;
  }

  public String getSourceUrl() {
    return sourceUrl;
  }

  public void setSourceUrl(String sourceUrl) {
    this.sourceUrl = sourceUrl;
  }

  public String getProvider() {
    return provider;
  }

  public void setProvider(String provider) {
    this.provider = provider;
  }

  public String getVideoId() {
    return videoId;
  }

  public void setVideoId(String videoId) {
    this.videoId = videoId;
  }

  public String getVideoTitle() {
    return videoTitle;
  }

  public void setVideoTitle(String videoTitle) {
    this.videoTitle = videoTitle;
  }

  public Integer getDurationSeconds() {
    return durationSeconds;
  }

  public void setDurationSeconds(Integer durationSeconds) {
    this.durationSeconds = durationSeconds;
  }

  public Integer getStartSeconds() {
    return startSeconds;
  }

  public void setStartSeconds(Integer startSeconds) {
    this.startSeconds = startSeconds;
  }

  public String getTranscriptNote() {
    return transcriptNote;
  }

  public void setTranscriptNote(String transcriptNote) {
    this.transcriptNote = transcriptNote;
  }

  public String getThumbnailUrl() {
    return thumbnailUrl;
  }

  public void setThumbnailUrl(String thumbnailUrl) {
    this.thumbnailUrl = thumbnailUrl;
  }

  public String getCaptionsUrl() {
    return captionsUrl;
  }

  public void setCaptionsUrl(String captionsUrl) {
    this.captionsUrl = captionsUrl;
  }

  public String getMuxAssetId() {
    return muxAssetId;
  }

  public void setMuxAssetId(String muxAssetId) {
    this.muxAssetId = muxAssetId;
  }

  public String getMuxPlaybackId() {
    return muxPlaybackId;
  }

  public void setMuxPlaybackId(String muxPlaybackId) {
    this.muxPlaybackId = muxPlaybackId;
  }

  public String getMuxStatus() {
    return muxStatus;
  }

  public void setMuxStatus(String muxStatus) {
    this.muxStatus = muxStatus;
  }

  public String getTextStatus() {
    return textStatus;
  }

  public void setTextStatus(String textStatus) {
    this.textStatus = textStatus;
  }

  public String getVideoStatus() {
    return videoStatus;
  }

  public void setVideoStatus(String videoStatus) {
    this.videoStatus = videoStatus;
  }

  public String getQuizStatus() {
    return quizStatus;
  }

  public void setQuizStatus(String quizStatus) {
    this.quizStatus = quizStatus;
  }
}
