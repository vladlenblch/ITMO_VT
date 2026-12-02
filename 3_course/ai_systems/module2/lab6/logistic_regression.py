import numpy as np


class LogisticRegression:
    def __init__(self, learning_rate=0.01, iterations=1000, method='gradient_descent'):
        self.learning_rate = learning_rate
        self.iterations = iterations
        self.method = method

    def _sigmoid(self, z):
        z = np.clip(z, -500, 500)
        return 1 / (1 + np.exp(-z))

    def _loss(self, y, probabilities):
        probabilities = np.clip(probabilities, 1e-15, 1 - 1e-15)
        return -np.mean(
            y * np.log(probabilities)
            + (1 - y) * np.log(1 - probabilities)
        )

    def fit(self, X, y):
        X = np.c_[np.ones(len(X)), np.array(X)]
        y = np.array(y)

        self.weights = np.zeros(X.shape[1])
        self.loss_history = []

        for _ in range(self.iterations):
            probabilities = self._sigmoid(X @ self.weights)
            gradient = X.T @ (probabilities - y) / len(y)

            if self.method == 'newton':
                diagonal = probabilities * (1 - probabilities)
                hessian = X.T @ (X * diagonal[:, None]) / len(y)
                step = np.linalg.pinv(hessian) @ gradient
            else:
                step = gradient

            self.weights -= self.learning_rate * step
            probabilities = self._sigmoid(X @ self.weights)
            self.loss_history.append(self._loss(y, probabilities))

    def predict_proba(self, X):
        X = np.c_[np.ones(len(X)), np.array(X)]
        return self._sigmoid(X @ self.weights)

    def predict(self, X):
        return (self.predict_proba(X) >= 0.5).astype(int)
