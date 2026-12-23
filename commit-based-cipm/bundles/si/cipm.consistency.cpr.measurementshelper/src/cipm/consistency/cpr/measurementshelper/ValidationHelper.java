package cipm.consistency.cpr.measurementshelper;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import cipm.consistency.base.shared.pcm.InMemoryPCM;
import cipm.consistency.bridge.monitoring.records.PCMContextRecord;
import cipm.consistency.runtime.pipeline.validation.IValidationProcessor;
import cipm.consistency.runtime.pipeline.validation.ValidationFeedbackComponent;
import cipm.consistency.runtime.pipeline.validation.data.ValidationData;

/**
 * Runs one self-validation (simulation + metric calculation) with the existing self-validation
 * component ({@link ValidationFeedbackComponent} by default).
 *
 * <p>Failures are never propagated: a failed, unavailable or empty validation is reported as an empty
 * {@link Optional}, so that callers can keep the currently accepted model state.</p>
 *
 * @author Martin Armbruster
 * @author Manar Mazkatli
 */
public class ValidationHelper {

    private static final Logger LOGGER = Logger.getLogger(ValidationHelper.class.getName());

    private final Supplier<IValidationProcessor> processorFactory;
    private IValidationProcessor validator;

    /**
     * Uses a {@link ValidationFeedbackComponent} (headless PCM simulator) that is created lazily on the
     * first validation.
     */
    public ValidationHelper() {
        this(ValidationHelper::createDefaultProcessor);
    }

    /**
     * @param validator the validation processor to use
     */
    public ValidationHelper(IValidationProcessor validator) {
        if (validator == null) {
            throw new IllegalArgumentException("Validation processor must not be null");
        }
        this.processorFactory = () -> validator;
        this.validator = validator;
    }

    private ValidationHelper(Supplier<IValidationProcessor> processorFactory) {
        this.processorFactory = processorFactory;
    }

    private static IValidationProcessor createDefaultProcessor() {
        try {
            return new ValidationFeedbackComponent();
        } catch (Exception e) {
            throw new IllegalStateException("Could not create the self-validation component", e);
        }
    }

    /**
     * Simulates the given PCM and validates the simulation results against the monitoring data.
     *
     * @param pcm the PCM to simulate; callers should pass an independent copy
     * @param monitoringData the monitoring data to validate against
     * @param taskName a unique name of the simulation run
     * @return the validation data, or empty if the simulation failed or produced no validation points
     */
    public Optional<ValidationData> validate(InMemoryPCM pcm, List<PCMContextRecord> monitoringData,
            String taskName) {
        IValidationProcessor processor;
        try {
            processor = getValidator();
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Self-validation component unavailable: " + e.getMessage(), e);
            return Optional.empty();
        }

        ValidationData result;
        try {
            result = processor.process(pcm, monitoringData, taskName);
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Self-validation '" + taskName + "' failed: " + e.getMessage(), e);
            return Optional.empty();
        } finally {
            try {
                processor.clearSimulationData();
            } catch (RuntimeException e) {
                LOGGER.log(Level.FINE, "Could not clear simulation data of '" + taskName + "'", e);
            }
        }

        if (result == null || result.isEmpty()) {
            LOGGER.warning("Self-validation '" + taskName + "' produced no validation points "
                    + "(simulation failed or simulator unreachable)");
            return Optional.empty();
        }
        return Optional.of(result);
    }

    /**
     * Original placeholder from ebe8020f6 (not yet implemented): simulates a copy of the PCM without
     * monitoring data and always returns {@code false}.
     */
    public boolean validate(InMemoryPCM pcm) {
        var copy = pcm.copyDeep();
        var result = validate(copy, List.of(), "reactions-validation");
        for (var vd : result.map(ValidationData::getValidationPoints).orElse(List.of())) {

        }
        return false;
    }

    private synchronized IValidationProcessor getValidator() {
        if (validator == null) {
            validator = processorFactory.get();
        }
        return validator;
    }
}
