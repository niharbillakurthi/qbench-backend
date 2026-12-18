package com.qbitforce.learning.content;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.qbitforce.learning.config.Time;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Fills default QBench Series marketing fields when empty; creates courses 2–4 if missing. */
@Component
@Order(5)
public class CourseSeriesSeed implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(CourseSeriesSeed.class);

  private final CourseRepository courses;
  private final ObjectMapper json;

  public CourseSeriesSeed(CourseRepository courses, ObjectMapper json) {
    this.courses = courses;
    this.json = json;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    Course devices =
        courses
            .findBySlugAndDeletedAtIsNull("q-bench")
            .orElseGet(
                () ->
                    courses.findBySlugAndDeletedAtIsNull("qbench").orElse(null));
    if (devices == null) {
      log.warn("CourseSeriesSeed skipped: q-bench course not found");
      return;
    }
    if (devices.getSeriesNumber() == null) {
      seedDevices(devices);
      courses.save(devices);
    }

    Course sens = ensurePublished("qbench-sens", "QBench-Sens", 2);
    if (sens.getSeriesNumber() == null
        || "Turn a resonator dip into a calibrated sensor readout.".equals(sens.getTagline())) {
      seedSensing(sens);
      courses.save(sens);
    }

    Course comm = ensurePublished("qbench-comm", "QBench-Comm", 3);
    if (comm.getSeriesNumber() == null) {
      seedCommunication(comm);
      courses.save(comm);
    }

    Course fourth = ensurePublished("course-4", "Course 4", 4);
    if (fourth.getSeriesNumber() == null) {
      seedOther(fourth);
      courses.save(fourth);
    }

    devices.setNextCourseId(sens.getId());
    sens.setNextCourseId(comm.getId());
    comm.setNextCourseId(fourth.getId());
    fourth.setNextCourseId(null);
    courses.saveAll(java.util.List.of(devices, sens, comm, fourth));
  }

  private Course ensurePublished(String slug, String title, int sortOrder) {
    return courses
        .findBySlugAndDeletedAtIsNull(slug)
        .orElseGet(
            () -> {
              LocalDateTime now = Time.now();
              Course course = new Course();
              course.setSlug(slug);
              course.setTitle(title);
              course.setDescription(title + " series course.");
              course.setProductTag("QBench");
              course.setStatus("PUBLISHED");
              course.setSortOrder(sortOrder);
              course.setSeriesStatus("AVAILABLE");
              course.setCreatedAt(now);
              course.setUpdatedAt(now);
              return courses.save(course);
            });
  }

  private void seedDevices(Course course) {
    course.setSeriesNumber(1);
    course.setTrack("DEVICES");
    course.setTagline("Build your first quantum resonator.");
    course.setShortLine("From first simulation to measured, benchmarked resonators.");
    course.setAccentColor("signal");
    course.setSeriesStatus("AVAILABLE");
    course.setDurationWeeks(14);
    course.setAudience("UG_PG");
    course.setBenchType("MODEL_3D");
    course.setBenchTourUrl("/bench-tour");
    course.setJourneyType("WEEKS");
    course.setKeyFacts(
        jsonArray(
            fact("14 weeks", "Duration"),
            fact("Room temperature", "Measurements"),
            fact("3 tiers", "Hardware kits"),
            fact("Certificate with QR", "Credential")));
    course.setWorkflowSteps(jsonArray("Design", "Simulate", "Fabricate", "Package", "Measure"));
    course.setOutcomes(
        jsonArray(
            Map.of(
                "title",
                "The real hardware workflow",
                "body",
                "The loop every superconducting chip goes through."),
            Map.of(
                "title",
                "Quantum building blocks",
                "body",
                "Resonators that read out qubits and link circuits."),
            Map.of(
                "title",
                "Fabricate by hand",
                "body",
                "Fiber laser, cutters, packaging and box modes.")));
    course.setJourney(
        jsonArray(
            week("W1-6", "Design and simulation"),
            week("W6-10", "Fabrication of MW resonators"),
            week("W10-12", "Packaging and characterization"),
            week("W12-14", "Measurement and readout software")));
    course.setTiers(
        jsonArray(
            tier("QBench Spark", "Design, build and measure at 5 GHz.", "1"),
            tier("QBench Build", "Laser-cut meanders, many on one line.", "2"),
            tier("QBench Score", "Characterize Q, from bench to cryostat.", "3")));
    course.setKitItems(
        jsonArray(
            "1064 nm fiber-laser cutter",
            "Rogers RO4003C boards",
            "50 Ω feedline, 18 GHz SMA",
            "Laser-cut Al / Cu parts",
            "Shielded resonator modules",
            "Stencils and fixtures",
            "EM simulation templates",
            "Python fit scripts (scikit-rf)",
            "VNA calibration and test guide"));
    course.setTools(
        jsonArray(
            "Qucs-S",
            "openEMS",
            "Palace",
            "KLayout",
            "Qiskit Metal",
            "KiCad",
            "Sonnet Lite"));
    course.setUpdatedAt(Time.now());
  }

  private void seedSensing(Course course) {
    course.setSeriesNumber(2);
    course.setTrack("SENSING");
    course.setTagline("Sense fields, films & micro-tilt at 5 GHz.");
    course.setShortLine("Seven hands-on labs from gap tuning to drift-locked readout on the bench feedline.");
    course.setAccentColor("sense");
    course.setSeriesStatus("AVAILABLE");
    course.setDurationWeeks(10);
    course.setAudience("PG");
    course.setBenchType("DIAGRAM");
    course.setJourneyType("MODES");
    course.setWorkflowSteps(jsonArray("Couple", "Tune", "Load", "Sense", "Lock"));
    course.setJourney(
        jsonArray(
            mode(
                "Gap & Micro-Tilt",
                "Coupling gap and micro-tilt",
                "Labs 01 & 04 — set the coupling gap and measure micro-tilt shifts on the 5 GHz dip."),
            mode(
                "Films & Dielectrics",
                "Thin films on the resonator",
                "Lab 02 — deposit and characterise dielectric films; watch Δf on the feedline trace."),
            mode(
                "Magnetic & Near-Field",
                "Fields at the antinode",
                "Labs 03, 05 & 06 — ferrite and near-field probes at the current antinode of the λ/2 strip."),
            mode(
                "Differential Drift Lock",
                "Stable readout",
                "Lab 07 — differential measurement and drift lock for a calibrated sensor output.")));
    course.setDiagramLabels(
        jsonArray(
            label("feedline", "50 Ω feedline", 12, 54),
            label("ref-ring", "Reference ring", 78, 30),
            label("gap", "Coupling gap", 38, 48),
            label("strip", "λ/2 Al strip", 55, 42),
            label("ferrite", "Ferrite at current antinode", 48, 28),
            label("split-ring", "Al split ring", 72, 58)));
    course.setKeyFacts(
        jsonArray(
            fact("5 GHz", "Resonator band"),
            fact("7 labs", "Hands-on"),
            fact("Room temperature", "Measurements"),
            fact("Certificate with QR", "Credential")));
    course.setKitItems(
        jsonArray(
            "RO4003C boards with 18 GHz SMAs",
            "100 µm Al rings and λ/2 strip resonators",
            "Patterned ferrite and dielectric samples",
            "Near-field H-loop probe and precision spacers",
            "Lab guide (7 labs and noise budgeting)",
            "Python f0, Q and S21 analysis scripts"));
    course.setTools(
        jsonArray("Vector network analyser", "Python / scikit-rf", "Near-field H-loop probe"));
    course.setUpdatedAt(Time.now());
  }

  private void seedCommunication(Course course) {
    course.setSeriesNumber(3);
    course.setTrack("COMMUNICATION");
    course.setTitle("QBench-Comm");
    course.setTagline("Microwave links for communication experiments.");
    course.setShortLine("Microwave links and entanglement experiments — syllabus coming soon.");
    course.setAccentColor("comm");
    course.setSeriesStatus("COMING_SOON");
    course.setAudience("PG");
    course.setUpdatedAt(Time.now());
  }

  private void seedOther(Course course) {
    course.setSeriesNumber(4);
    course.setTrack("OTHER");
    course.setTitle("Course 4");
    course.setTagline("Next QBench series installment.");
    course.setShortLine("A fourth series course — details coming soon.");
    course.setAccentColor("other");
    course.setSeriesStatus("COMING_SOON");
    course.setUpdatedAt(Time.now());
  }

  private String jsonArray(Object... entries) {
    ArrayNode array = json.createArrayNode();
    for (Object entry : entries) {
      if (entry instanceof Map<?, ?> map) {
        var obj = array.addObject();
        map.forEach((key, value) -> obj.put(String.valueOf(key), String.valueOf(value)));
      } else {
        array.add(String.valueOf(entry));
      }
    }
    try {
      return json.writeValueAsString(array);
    } catch (Exception exception) {
      throw new IllegalStateException(exception);
    }
  }

  private static Map<String, String> fact(String value, String label) {
    Map<String, String> row = new LinkedHashMap<>();
    row.put("value", value);
    row.put("label", label);
    return row;
  }

  private static Map<String, String> week(String weeks, String title) {
    Map<String, String> row = new LinkedHashMap<>();
    row.put("weeks", weeks);
    row.put("title", title);
    return row;
  }

  private static Map<String, String> mode(String mode, String title, String body) {
    Map<String, String> row = new LinkedHashMap<>();
    row.put("mode", mode);
    row.put("title", title);
    row.put("body", body);
    return row;
  }

  private static Map<String, String> tier(String name, String body, String tier) {
    Map<String, String> row = new LinkedHashMap<>();
    row.put("name", name);
    row.put("body", body);
    row.put("tier", tier);
    return row;
  }

  private static Map<String, String> item(String item, String use) {
    Map<String, String> row = new LinkedHashMap<>();
    row.put("item", item);
    row.put("use", use);
    return row;
  }

  private static Map<String, String> tool(String name, String use) {
    Map<String, String> row = new LinkedHashMap<>();
    row.put("name", name);
    row.put("use", use);
    return row;
  }

  private static Map<String, Object> label(String id, String label, int x, int y) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", id);
    row.put("label", label);
    row.put("x", x);
    row.put("y", y);
    return row;
  }
}